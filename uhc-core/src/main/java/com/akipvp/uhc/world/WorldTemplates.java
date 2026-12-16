package com.akipvp.uhc.world;

import com.akipvp.uhc.util.Lang;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Biome;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * Pregenerated template worlds ({@code openuhc_template_N}): seeds without ocean near the centre, centred on 0,0,
 * with the middle chunks already generated. Each game copies one at random on another thread, so starting a game
 * only loads a finished world and the server does not freeze.
 * <p>
 * Templates are made slowly on purpose: one world at a time, few chunks at once, a pause between worlds, and the
 * work waits while a game runs or the TPS is low. They are never made on startup: an admin asks with
 * {@code /uhc templates create <amount>} (only missing ones are made).
 */
public final class WorldTemplates {

    public static final String PREFIX = "openuhc_template_";
    private static final Set<Biome> OCEAN = Set.of(Biome.OCEAN, Biome.DEEP_OCEAN, Biome.COLD_OCEAN, Biome.DEEP_COLD_OCEAN,
            Biome.FROZEN_OCEAN, Biome.DEEP_FROZEN_OCEAN, Biome.LUKEWARM_OCEAN, Biome.DEEP_LUKEWARM_OCEAN, Biome.WARM_OCEAN);
    private static final String READY_FILE = "openuhc-ready.txt";

    private final JavaPlugin plugin;
    private final BooleanSupplier gameRunning;
    private final Random rnd = new Random();
    private boolean working;
    private boolean stop;
    private String current = "";

    public WorldTemplates(JavaPlugin plugin, BooleanSupplier gameRunning) {
        this.plugin = plugin;
        this.gameRunning = gameRunning;
    }

    public boolean working() { return working; }
    public String current() { return current; }
    /** Stops after the world being made now. */
    public void stop() { stop = true; }

    private ConfigurationSection cfg() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("templates");
        return c != null ? c : plugin.getConfig().createSection("templates");
    }

    public int pregenRadius() { return Math.min(1000, cfg().getInt("pregenerate-radius", 320)); }

    /**
     * Folder where the server keeps named worlds. Newer servers use world/dimensions/minecraft; older ones use the
     * server folder. Taken from the parent folder of an extra loaded world (nether, end...) when there is one.
     */
    public static File worldsFolder() {
        List<World> ws = Bukkit.getWorlds();
        for (int i = 1; i < ws.size(); i++) {
            File f = ws.get(i).getWorldFolder();
            if (f != null && f.getParentFile() != null) return f.getParentFile();
        }
        File modern = new File(Bukkit.getWorldContainer(), "world/dimensions/minecraft");
        return modern.isDirectory() ? modern : Bukkit.getWorldContainer();
    }

    static List<File> possibleFolders() {
        Map<String, File> m = new LinkedHashMap<>();
        for (File f : List.of(worldsFolder(), new File(Bukkit.getWorldContainer(), "world/dimensions/minecraft"), Bukkit.getWorldContainer())) {
            try {
                if (f.isDirectory()) m.putIfAbsent(f.getCanonicalPath(), f);
            } catch (IOException ignored) { }
        }
        return new ArrayList<>(m.values());
    }

    /** Real folder of a world (the one with region/, level.dat or the ready mark), or null. */
    static File folderOf(String name) {
        for (File base : possibleFolders()) {
            File d = new File(base, name);
            if (new File(d, READY_FILE).isFile() || new File(d, "region").isDirectory() || new File(d, "level.dat").isFile()) return d;
        }
        return null;
    }

    static boolean finished(String name) {
        File d = folderOf(name);
        return d != null && new File(d, READY_FILE).isFile();
    }

    /** Finished templates. */
    public List<File> list() {
        Map<String, File> byName = new TreeMap<>();
        for (File base : possibleFolders()) {
            File[] fs = base.listFiles((d, n) -> n.startsWith(PREFIX));
            if (fs != null) for (File f : fs) if (new File(f, READY_FILE).exists()) byName.putIfAbsent(f.getName(), f);
        }
        return new ArrayList<>(byName.values());
    }

    /**
     * Copies a random template into the worlds folder under {@code target} (off the main thread). Completes with the
     * template seed (so chunks that were not pregenerated still match), or null when there are no templates.
     */
    public CompletableFuture<Long> copyRandom(String target) {
        List<File> l = list();
        if (l.isEmpty()) return CompletableFuture.completedFuture(null);
        File source = l.get(rnd.nextInt(l.size()));
        Path dst = new File(worldsFolder(), target).toPath();
        return CompletableFuture.supplyAsync(() -> {
            try (Stream<Path> s = Files.walk(source.toPath())) {
                for (Path x : (Iterable<Path>) s::iterator) {
                    Path rel = source.toPath().relativize(x);
                    String n = rel.getFileName() == null ? "" : rel.getFileName().toString();
                    if (n.equals("session.lock") || n.equals("uid.dat") || n.equals(READY_FILE)) continue;
                    Path t = dst.resolve(rel.toString());
                    if (Files.isDirectory(x)) Files.createDirectories(t);
                    else Files.copy(x, t, StandardCopyOption.REPLACE_EXISTING);
                }
                long seed = 0L;
                for (String line : Files.readAllLines(new File(source, READY_FILE).toPath())) {
                    if (line.startsWith("seed=")) try { seed = Long.parseLong(line.substring(5).trim()); } catch (NumberFormatException ignored) { }
                }
                return seed;
            } catch (IOException ex) {
                plugin.getLogger().warning("[Templates] Could not copy " + source.getName() + ": " + ex.getMessage());
                return null;
            }
        });
    }

    // ------------------------------------------------------------------ creating templates

    /** Wait: a game is running or the server is slow. */
    private boolean busy() {
        if (gameRunning.getAsBoolean()) return true;
        double min = cfg().getDouble("min-tps", 18.5);
        try { return Bukkit.getTPS()[0] < min; } catch (Throwable t) { return false; }
    }

    /** Makes the missing templates until there are {@code amount}. */
    public void create(CommandSender who, int amount) {
        if (working) { who.sendMessage(Lang.msg("templates.already-working", "name", current)); return; }
        Deque<String> queue = new ArrayDeque<>();
        for (int i = 1; i <= amount; i++) {
            String n = PREFIX + i;
            if (!finished(n)) queue.add(n);
        }
        if (queue.isEmpty()) { who.sendMessage(Lang.msg("templates.all-ready")); return; }
        working = true;
        stop = false;
        who.sendMessage(Lang.msg("templates.starting", "count", queue.size()));
        next(who, queue);
    }

    private void next(CommandSender who, Deque<String> queue) {
        if (stop) { queue.clear(); stop = false; }
        String n = queue.peek();
        if (n == null) {
            working = false;
            current = "";
            who.sendMessage(Lang.msg("templates.done"));
            return;
        }
        if (busy()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> next(who, queue), 20L * 30);
            return;
        }
        queue.poll();
        current = n;
        who.sendMessage(Lang.msg("templates.seed-search", "name", n));
        // one attempt at a time, with pauses: creating many worlds in the same tick kills the server
        Bukkit.getScheduler().runTaskLater(plugin, () -> attempt(who, queue, n, 0), 20L);
    }

    private void attempt(CommandSender who, Deque<String> queue, String n, int i) {
        int checkRadius = Math.min(1000, cfg().getInt("ocean-check-radius", 600));
        int attempts = cfg().getInt("attempts", 40);
        double maxOcean = cfg().getDouble("max-ocean", 0.10);
        long pause = 20L * Math.max(5, cfg().getInt("pause-between-maps", 60));
        if (i >= attempts) {
            who.sendMessage(Lang.msg("templates.no-seed", "name", n, "attempts", attempts));
            Bukkit.getScheduler().runTaskLater(plugin, () -> next(who, queue), pause);
            return;
        }
        if (busy()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> attempt(who, queue, n, i), 20L * 30);
            return;
        }
        long seed = rnd.nextLong();
        File old = folderOf(n); // leftovers of an unfinished attempt
        if (old != null) deleteFolder(old.toPath());
        World w = new WorldCreator(n).seed(seed).keepSpawnLoaded(TriState.FALSE).createWorld();
        if (w == null) { Bukkit.getScheduler().runTaskLater(plugin, () -> attempt(who, queue, n, i + 1), 40L); return; }
        w.setAutoSave(false);
        double ocean = oceanFraction(w, checkRadius);
        boolean dryCentre = oceanFraction(w, 250) == 0;
        if (ocean <= maxOcean && dryCentre) {
            int pregen = pregenRadius();
            who.sendMessage(Lang.msg("templates.generating", "name", n, "seed", seed, "ocean", Math.round(ocean * 100), "attempt", i + 1));
            pregenerate(w, pregen, who, n).thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
                w.setSpawnLocation(0, w.getHighestBlockYAt(0, 0) + 1, 0);
                File folder = w.getWorldFolder();
                Bukkit.unloadWorld(w, true);
                File real = folderOf(n);
                if (real == null) real = folder;
                try {
                    Files.writeString(new File(real, READY_FILE).toPath(), "seed=" + seed + "\n");
                } catch (IOException ex) {
                    plugin.getLogger().warning("[Templates] Could not mark " + n + " as ready: " + ex.getMessage());
                }
                who.sendMessage(Lang.msg("templates.ready", "name", n));
                Bukkit.getScheduler().runTaskLater(plugin, () -> next(who, queue), pause);
            }));
            return;
        }
        File folder = w.getWorldFolder();
        Bukkit.unloadWorld(w, false);
        File real = folderOf(n);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            deleteFolder(folder.toPath());
            if (real != null) deleteFolder(real.toPath());
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> attempt(who, queue, n, i + 1), 40L);
    }

    /** Share of ocean biome in a grid around 0,0 (biome provider only, no chunks generated). */
    private static double oceanFraction(World w, int radius) {
        int step = Math.max(16, radius / 12), total = 0, ocean = 0;
        var prov = w.vanillaBiomeProvider();
        for (int x = -radius; x <= radius; x += step)
            for (int z = -radius; z <= radius; z += step) {
                total++;
                if (OCEAN.contains(prov.getBiome(w, x, 63, z))) ocean++;
            }
        return total == 0 ? 0 : ocean / (double) total;
    }

    /** Generates the chunks of a 2*radius square around 0,0, a few at a time, from the centre outwards. */
    private CompletableFuture<Void> pregenerate(World w, int radius, CommandSender who, String n) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        int r = radius >> 4;
        List<long[]> order = new ArrayList<>();
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) order.add(new long[]{x, z});
        order.sort(Comparator.comparingLong(c -> c[0] * c[0] + c[1] * c[1]));
        Deque<long[]> pending = new ArrayDeque<>(order);
        AtomicInteger inFlight = new AtomicInteger();
        int total = pending.size(), maxInFlight = Math.max(1, cfg().getInt("chunks-at-once", 2));
        int[] notice = {25};
        Runnable[] step = new Runnable[1];
        step[0] = () -> {
            int made = total - pending.size() - inFlight.get();
            if (made * 100 >= notice[0] * total && notice[0] < 100) {
                who.sendMessage(Lang.msg("templates.progress", "name", n, "percent", notice[0]));
                notice[0] += 25;
            }
            if (inFlight.get() == 0 && !pending.isEmpty() && busy()) {
                Bukkit.getScheduler().runTaskLater(plugin, step[0], 100L);
                return;
            }
            while (inFlight.get() < maxInFlight && !pending.isEmpty()) {
                long[] c = pending.poll();
                inFlight.incrementAndGet();
                w.getChunkAtAsync((int) c[0], (int) c[1], true).whenComplete((ch, err) -> {
                    inFlight.decrementAndGet();
                    if (ch != null) w.unloadChunkRequest(ch.getX(), ch.getZ());
                    Bukkit.getScheduler().runTask(plugin, step[0]);
                });
            }
            if (pending.isEmpty() && inFlight.get() == 0 && !done.isDone()) done.complete(null);
        };
        Bukkit.getScheduler().runTask(plugin, step[0]);
        return done;
    }

    public static void deleteFolder(Path p) {
        if (!Files.exists(p)) return;
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder()).forEach(x -> { try { Files.deleteIfExists(x); } catch (IOException ignored) { } });
        } catch (IOException ignored) { }
    }
}
