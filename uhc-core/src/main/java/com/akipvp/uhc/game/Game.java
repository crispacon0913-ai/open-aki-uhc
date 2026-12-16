package com.akipvp.uhc.game;

import com.akipvp.uhc.OpenAkiUhcPlugin;
import com.akipvp.uhc.api.GamePhase;
import com.akipvp.uhc.api.UhcGame;
import com.akipvp.uhc.api.event.UhcGameEndEvent;
import com.akipvp.uhc.api.event.UhcGameStartEvent;
import com.akipvp.uhc.api.event.UhcPhaseChangeEvent;
import com.akipvp.uhc.api.event.UhcPlayerEliminatedEvent;
import com.akipvp.uhc.api.event.UhcSidebarEvent;
import com.akipvp.uhc.util.Lang;
import com.akipvp.uhc.util.Text;
import com.akipvp.uhc.world.WorldTemplates;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The UHC game: one at a time, in its own world (copied from a pregenerated template when there is one).
 * Teams of 1 to 10, staged scatter (one team at a time so the server does not freeze), grace period,
 * Final Heal, border phases that never kill (players caught by the border are lifted to the surface inside),
 * reconnect window, combat log, death chests and team colours. The last team alive wins.
 */
public final class Game implements Listener, UhcGame {

    public static final String WORLD_PREFIX = "openuhc_game_";
    public static final String PERM_HOST = "openuhc.host";
    public static final String PERM_ADMIN = "openuhc.admin";

    private static final NamedTextColor[] COLORS = {NamedTextColor.RED, NamedTextColor.BLUE, NamedTextColor.GREEN, NamedTextColor.YELLOW,
            NamedTextColor.AQUA, NamedTextColor.LIGHT_PURPLE, NamedTextColor.GOLD, NamedTextColor.DARK_GREEN, NamedTextColor.DARK_AQUA,
            NamedTextColor.DARK_PURPLE, NamedTextColor.DARK_RED, NamedTextColor.WHITE, NamedTextColor.GRAY, NamedTextColor.DARK_BLUE};
    private static final int SIDEBAR_LINES = 15;
    private static final long COMBAT_MS = 15_000L;

    private final OpenAkiUhcPlugin plugin;
    private final Settings settings = new Settings();
    private final Random rnd = new Random();
    private final NamespacedKey playerKey;

    private GamePhase phase = GamePhase.IDLE;
    private UUID host;
    /** Signed up in the lobby. */
    private final Set<UUID> registered = new LinkedHashSet<>();
    /** Alive in game (disconnected players inside the reconnect window included). */
    private final Set<UUID> alive = new LinkedHashSet<>();
    /** Everyone inside the game: alive, eliminated and spectators. */
    private final Set<UUID> inside = new LinkedHashSet<>();
    /** Being teleported by the game itself (teleport and world-change listeners ignore them). */
    private final Set<UUID> moving = new HashSet<>();
    private final Map<UUID, Integer> teamOf = new HashMap<>();
    /** Team picked in the lobby (0-based). Players who do not pick are placed at random. */
    private final Map<UUID, Integer> picked = new HashMap<>();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Long> disconnectedAt = new HashMap<>();
    private final Map<UUID, Location> lastPos = new HashMap<>();
    private final Map<UUID, ItemStack[]> savedInv = new HashMap<>();
    private final Map<UUID, Long> lastHit = new HashMap<>();
    private final Map<UUID, UUID> lastAttacker = new HashMap<>();
    private final List<UUID> everPlayed = new ArrayList<>();

    private World world;
    private Long templateSeed;
    private long tick;
    private boolean pvp, borderClosing, borderManual, borderShrinking, healed, endFired;
    private final List<Integer> borderPhases = new ArrayList<>();
    private int borderPhase = -1;
    private int teamsAtStart;
    private int toScatter, scattered;
    private BossBar bar;
    private BukkitTask gameTask, scatterTask, watchTask;

    private GoldenHeads goldenHeads;

    public Game(OpenAkiUhcPlugin plugin) {
        this.plugin = plugin;
        this.playerKey = new NamespacedKey(plugin, "game_world");
        settings.reset(plugin.getConfig().getConfigurationSection("defaults"));
    }

    public void attachGoldenHeads(GoldenHeads gh) { this.goldenHeads = gh; }

    // ------------------------------------------------------------------ API (UhcGame)

    @Override public GamePhase phase() { return phase; }
    @Override public UUID host() { return host; }
    @Override public World world() { return world; }
    @Override public Set<UUID> participants() {
        return Collections.unmodifiableSet(phase == GamePhase.LOBBY ? new LinkedHashSet<>(registered) : new LinkedHashSet<>(inside));
    }
    @Override public Set<UUID> alive() { return Collections.unmodifiableSet(new LinkedHashSet<>(alive)); }
    @Override public boolean isAlive(UUID player) { return alive.contains(player); }
    @Override public int teamSize() { return settings.get("team"); }
    @Override public int teamOf(UUID player) { return teamOf.getOrDefault(player, -1); }
    @Override public List<UUID> teamMembers(int team) {
        List<UUID> l = new ArrayList<>();
        for (var e : teamOf.entrySet()) if (e.getValue() == team) l.add(e.getKey());
        return l;
    }
    @Override public Set<Integer> aliveTeams() {
        Set<Integer> s = new LinkedHashSet<>();
        for (UUID id : alive) { Integer t = teamOf.get(id); if (t != null) s.add(t); }
        return s;
    }
    @Override public int kills(UUID player) { return kills.getOrDefault(player, 0); }
    @Override public Map<UUID, Integer> allKills() { return Map.copyOf(kills); }
    @Override public long elapsedSeconds() { return tick / 20; }
    @Override public boolean isPvpEnabled() { return pvp; }
    @Override public double borderSize() { return world == null ? 0 : world.getWorldBorder().getSize(); }
    @Override public int setting(String key) { return settings.get(key); }
    @Override public boolean scenario(String key) { return settings.on(key); }

    public Settings settings() { return settings; }

    /** The game world while the game runs (scatter included). Scenarios and golden heads only work here. */
    public boolean isGameWorld(World w) {
        return w != null && world != null && w.equals(world) && (phase == GamePhase.SCATTERING || phase == GamePhase.PLAYING);
    }

    /** The game world at any phase. */
    public boolean isMapWorld(World w) { return w != null && world != null && w.equals(world); }

    /** Any world made by this plugin for a game (also leftovers). */
    public static boolean isUhcWorldName(World w) { return w != null && w.getName().startsWith(WORLD_PREFIX); }

    /** A game is generating, scattering or running (templates wait). */
    public boolean busy() { return phase == GamePhase.GENERATING || phase == GamePhase.SCATTERING || phase == GamePhase.PLAYING; }

    public boolean isRegistered(UUID id) { return registered.contains(id); }
    public int registeredCount() { return registered.size(); }

    private boolean solo() { return settings.get("team") <= 1; }

    private void setPhase(GamePhase to) {
        GamePhase from = phase;
        if (from == to) return;
        phase = to;
        Bukkit.getPluginManager().callEvent(new UhcPhaseChangeEvent(this, from, to));
    }

    // ------------------------------------------------------------------ lobby

    public boolean create(Player p) {
        if (phase != GamePhase.IDLE) { p.sendMessage(Lang.msg("game.already-open")); return false; }
        if (!p.hasPermission(PERM_HOST)) { p.sendMessage(Lang.msg("no-permission")); return false; }
        settings.reset(plugin.getConfig().getConfigurationSection("defaults"));
        host = p.getUniqueId();
        registered.clear();
        picked.clear();
        registered.add(host);
        endFired = false;
        setPhase(GamePhase.LOBBY);
        Component join = Lang.text("game.join-button").clickEvent(ClickEvent.runCommand("/uhc join"));
        Bukkit.broadcast(Lang.msg("game.opened", "host", p.getName()).append(Component.space()).append(join));
        return true;
    }

    public void join(Player p) {
        if (phase != GamePhase.LOBBY) {
            if ((phase == GamePhase.PLAYING || phase == GamePhase.SCATTERING) && world != null) { spectate(p); return; }
            p.sendMessage(Lang.msg("game.none-open"));
            return;
        }
        if (!registered.add(p.getUniqueId())) { p.sendMessage(Lang.msg("game.already-joined")); return; }
        notifyGame(Lang.msg("game.joined", "player", p.getName(), "count", registered.size()));
        if (!solo() && !settings.on("random-teams"))
            p.sendMessage(Lang.msg("game.pick-team-hint", "max", teamsToPick()));
    }

    /** How many teams are offered to pick: the needed ones plus two spare. */
    public int teamsToPick() {
        int size = Math.max(1, settings.get("team"));
        int highest = 0;
        for (int v : picked.values()) highest = Math.max(highest, v + 1);
        return Math.min(100, Math.max(highest, (registered.size() + size - 1) / size + 2));
    }

    public List<String> pickedMembers(int team) {
        List<String> l = new ArrayList<>();
        for (UUID id : registered) {
            Integer e = picked.get(id);
            if (e == null || e != team) continue;
            String n = Bukkit.getOfflinePlayer(id).getName();
            l.add(n == null ? "?" : n);
        }
        return l;
    }

    /** team &lt; 0 = random. */
    public void pickTeam(Player p, int team) {
        if (phase != GamePhase.LOBBY) { p.sendMessage(Lang.msg("team.only-lobby")); return; }
        if (solo()) { p.sendMessage(Lang.msg("team.solo")); return; }
        if (settings.on("random-teams")) { p.sendMessage(Lang.msg("team.random-only")); return; }
        if (!registered.contains(p.getUniqueId())) { p.sendMessage(Lang.msg("team.join-first")); return; }
        if (team < 0) {
            if (picked.remove(p.getUniqueId()) != null) p.sendMessage(Lang.msg("team.random"));
            return;
        }
        if (team >= 100) return;
        Integer before = picked.get(p.getUniqueId());
        if (before != null && before == team) return;
        if (pickedMembers(team).size() >= settings.get("team")) { p.sendMessage(Lang.msg("team.full")); return; }
        picked.put(p.getUniqueId(), team);
        notifyGame(Lang.msg("team.picked", "player", p.getName(), "team", team + 1));
    }

    public void leave(Player p) {
        UUID id = p.getUniqueId();
        if (phase == GamePhase.LOBBY) {
            if (id.equals(host)) { cancel(Lang.get("reason.host-left")); return; }
            if (registered.remove(id)) { picked.remove(id); notifyGame(Lang.msg("game.left-list", "player", p.getName())); }
            else p.sendMessage(Lang.msg("game.not-in"));
            return;
        }
        if (inside.contains(id)) {
            if (alive.contains(id)) eliminate(id, null, UhcPlayerEliminatedEvent.Cause.LEFT, rem -> Lang.msg("death.left", "remaining", rem, "player", p.getName()));
            sendToLobby(p);
            inside.remove(id);
            checkEnd();
        } else p.sendMessage(Lang.msg("game.not-in"));
    }

    public void cancel(String reason) {
        if (phase == GamePhase.IDLE) return;
        notifyGame(Lang.msg("game.cancelled", "reason", reason));
        fireEnd(-1, List.of(), true);
        close();
    }

    // ------------------------------------------------------------------ add players (host / admin)

    /** In the lobby it signs the player up; in game it puts them into play. team &lt; 0 = no preference. */
    public void add(CommandSender who, Player o, int team) {
        UUID id = o.getUniqueId();
        if (phase == GamePhase.LOBBY) {
            if (registered.add(id)) notifyGame(Lang.msg("game.added", "player", o.getName(), "by", who.getName(), "count", registered.size()));
            if (team >= 0 && !solo()) {
                if (pickedMembers(team).size() < settings.get("team")) picked.put(id, team);
            }
            return;
        }
        if (phase == GamePhase.SCATTERING) { who.sendMessage(Lang.msg("game.wait-scatter")); return; }
        if (phase != GamePhase.PLAYING || world == null) { who.sendMessage(Lang.msg("game.none-running")); return; }
        if (alive.contains(id)) { who.sendMessage(Lang.msg("game.already-playing", "player", o.getName())); return; }
        World w = world;
        Set<Integer> aliveTeams = aliveTeams();
        int t;
        if (!solo() && team >= 0 && aliveTeams.contains(team)) t = team;
        else {
            t = 0;
            for (int v : teamOf.values()) t = Math.max(t, v + 1);
        }
        Player mate = null;
        for (UUID v : alive) if (teamOf.get(v) != null && teamOf.get(v) == t) { mate = Bukkit.getPlayer(v); if (mate != null) break; }
        teamOf.put(id, t);
        alive.add(id);
        inside.add(id);
        if (!everPlayed.contains(id)) everPlayed.add(id);
        teamsAtStart = Math.max(teamsAtStart, aliveTeams().size());
        Consumer<Location> bring = l -> {
            moving.add(id);
            o.teleportAsync(l).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                moving.remove(id);
                if (!o.isOnline() || world != w || !o.getWorld().equals(w)) { alive.remove(id); inside.remove(id); checkEnd(); return; }
                prepare(o);
                for (UUID x : new ArrayList<>(boards.keySet())) {
                    Player px = Bukkit.getPlayer(x);
                    if (px != null && !px.equals(o) && px.getWorld().equals(w)) giveBoard(px);
                }
            }));
        };
        notifyGame(solo() ? Lang.msg("game.added-ingame", "player", o.getName(), "by", who.getName())
                : Lang.msg("game.added-ingame-team", "player", o.getName(), "team", t + 1, "by", who.getName()));
        if (mate != null) { bring.accept(mate.getLocation()); return; }
        var border = w.getWorldBorder();
        int radius = Math.max(16, (int) (border.getSize() * 0.35));
        List<int[]> used = new ArrayList<>();
        for (UUID v : alive) { Player x = Bukkit.getPlayer(v); if (x != null && x.getWorld().equals(w)) used.add(new int[]{x.getLocation().getBlockX(), x.getLocation().getBlockZ()}); }
        findSpot(w, border.getCenter(), radius, used, 8, spot ->
                bring.accept(new Location(w, spot[0] + 0.5, w.getHighestBlockYAt(spot[0], spot[1]) + 1, spot[1] + 0.5)));
    }

    // ------------------------------------------------------------------ start

    public void start(CommandSender who) {
        if (phase != GamePhase.LOBBY) { who.sendMessage(Lang.msg("game.none-open")); return; }
        List<Player> players = new ArrayList<>();
        for (UUID id : registered) {
            Player o = Bukkit.getPlayer(id);
            if (o != null) players.add(o);
        }
        if (players.isEmpty()) { who.sendMessage(Lang.msg("game.nobody")); return; }
        int min = plugin.getConfig().getInt("game.min-players", 2);
        if (players.size() < min && !who.hasPermission(PERM_ADMIN)) { who.sendMessage(Lang.msg("game.not-enough", "min", min)); return; }
        setPhase(GamePhase.GENERATING);
        String name = WORLD_PREFIX + Long.toString(System.currentTimeMillis() % 1_000_000L, 36);
        notifyGame(Lang.msg("game.preparing-map"));
        plugin.templates().copyRandom(name).thenAccept(seed -> Bukkit.getScheduler().runTask(plugin, () -> {
            boolean ok = seed != null;
            templateSeed = seed;
            if (phase != GamePhase.GENERATING) { WorldTemplates.deleteFolder(new File(WorldTemplates.worldsFolder(), name).toPath()); return; }
            if (!ok) notifyGame(Lang.msg("game.no-templates"));
            generateAndStart(players, name, ok);
        }));
    }

    private void generateAndStart(List<Player> all, String name, boolean fromTemplate) {
        List<Player> players = new ArrayList<>();
        for (Player o : all) if (o.isOnline()) players.add(o);
        if (players.isEmpty()) { cancel(Lang.get("reason.nobody-online")); return; }
        if (!fromTemplate) WorldTemplates.deleteFolder(new File(WorldTemplates.worldsFolder(), name).toPath());
        WorldCreator wc = new WorldCreator(name);
        if (!fromTemplate) wc.seed(rnd.nextLong());
        else if (templateSeed != null && templateSeed != 0L) wc.seed(templateSeed);
        World w = wc.createWorld();
        if (w == null) { notifyGame(Lang.msg("game.world-failed")); fireEnd(-1, List.of(), true); close(); return; }
        world = w;
        w.setAutoSave(false);
        disconnectedAt.clear();
        lastPos.clear();
        savedInv.clear();
        lastHit.clear();
        lastAttacker.clear();
        for (Chunk c : w.getLoadedChunks()) plugin.scenarios().enrich(c);
        if (watchTask != null) watchTask.cancel();
        watchTask = Bukkit.getScheduler().runTaskTimer(plugin, this::watch, 20L, 20L);
        w.setGameRule(GameRule.NATURAL_REGENERATION, settings.on("natural-regen"));
        w.setGameRule(GameRule.ANNOUNCE_ADVANCEMENTS, false);
        w.setGameRule(GameRule.KEEP_INVENTORY, false);
        w.setGameRule(GameRule.DO_IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRule.SPAWN_RADIUS, 0);
        w.setPVP(false);
        w.setSpawnLimit(SpawnCategory.MONSTER, 8);
        w.setSpawnLimit(SpawnCategory.ANIMAL, 6);
        w.setSpawnLimit(SpawnCategory.WATER_ANIMAL, 2);
        w.setSpawnLimit(SpawnCategory.AMBIENT, 1);
        w.setTime(1000);
        Location centre = w.getSpawnLocation();
        w.getWorldBorder().setCenter(centre.getBlockX() + 0.5, centre.getBlockZ() + 0.5);
        w.getWorldBorder().setSize(settings.get("border"));
        w.getWorldBorder().setWarningDistance(15);
        w.getWorldBorder().setDamageAmount(0.0); // the border never kills: players are lifted to the surface inside

        alive.clear();
        inside.clear();
        teamOf.clear();
        kills.clear();
        everPlayed.clear();
        tick = 0;
        pvp = false;
        borderClosing = false;
        borderManual = false;
        borderShrinking = false;
        borderPhase = -1;
        computeBorderPhases();
        healed = false;

        // teams: first the ones picked in the lobby, the rest at random
        Collections.shuffle(players, rnd);
        int size = Math.max(1, settings.get("team"));
        Map<Integer, List<Player>> byPick = new TreeMap<>();
        List<Player> loose = new ArrayList<>();
        for (Player p : players) {
            Integer e = size > 1 && !settings.on("random-teams") ? picked.get(p.getUniqueId()) : null;
            List<Player> l = e == null ? null : byPick.computeIfAbsent(e, k -> new ArrayList<>());
            if (l != null && l.size() < size) l.add(p);
            else loose.add(p);
        }
        List<List<Player>> teams = new ArrayList<>(byPick.values());
        for (int i = 0; i < loose.size(); i += size) teams.add(new ArrayList<>(loose.subList(i, Math.min(loose.size(), i + size))));
        teamsAtStart = teams.size();
        removeBoards();
        for (int i = 0; i < teams.size(); i++)
            for (Player p : teams.get(i)) {
                teamOf.put(p.getUniqueId(), i);
                alive.add(p.getUniqueId());
                inside.add(p.getUniqueId());
                everPlayed.add(p.getUniqueId());
            }
        int radius = Math.max(30, (int) (settings.get("border") * 0.4));
        if (fromTemplate) radius = Math.min(radius, plugin.templates().pregenRadius() - 24);
        final int scatterRadius = Math.max(16, radius);

        bar = BossBar.bossBar(Lang.text("bar.scatter", "percent", 0, "done", 0, "total", players.size()), 0f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        for (Player p : players) p.showBossBar(bar);
        setPhase(GamePhase.SCATTERING);
        toScatter = players.size();
        scattered = 0;
        notifyGame(Lang.msg("game.scattering"));

        // staged scatter: one team every few ticks, and the next waits until the previous arrived
        ArrayDeque<List<Player>> queue = new ArrayDeque<>(teams);
        List<int[]> used = new ArrayList<>();
        boolean[] busyStep = {false};
        long every = Math.max(1, plugin.getConfig().getInt("game.scatter-interval-ticks", 10));
        scatterTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (world != w || phase != GamePhase.SCATTERING) { stopScatter(); return; }
            if (busyStep[0]) return;
            List<Player> team = queue.poll();
            if (team == null) { stopScatter(); release(); return; }
            busyStep[0] = true;
            findSpot(w, centre, scatterRadius, used, 8, spot -> {
                used.add(spot);
                int[] left = {team.size()};
                for (int k = 0; k < team.size(); k++) {
                    Player p = team.get(k);
                    Runnable done = () -> {
                        scattered++;
                        updateScatterBar();
                        if (--left[0] <= 0) busyStep[0] = false;
                    };
                    if (!p.isOnline() || !alive.contains(p.getUniqueId())) { done.run(); continue; }
                    int px = spot[0] + (k % 2) * 2, pz = spot[1] + (k / 2) * 2;
                    Location l = new Location(w, px + 0.5, w.getHighestBlockYAt(px, pz) + 1, pz + 0.5);
                    moving.add(p.getUniqueId());
                    p.teleportAsync(l).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                        moving.remove(p.getUniqueId());
                        if (p.isOnline() && world == w && p.getWorld().equals(w)) prepare(p);
                        done.run();
                    }));
                }
            });
        }, 1L, every);
    }

    /** A spot far from other teams that is not water or lava (loads only that chunk). */
    private void findSpot(World w, Location centre, int radius, List<int[]> used, int attempts, Consumer<int[]> ready) {
        int[] best = null;
        double bestD = -1;
        for (int i = 0; i < 12; i++) {
            int x = centre.getBlockX() + rnd.nextInt(radius * 2) - radius, z = centre.getBlockZ() + rnd.nextInt(radius * 2) - radius;
            double d = Double.MAX_VALUE;
            for (int[] u : used) d = Math.min(d, Math.hypot(u[0] - x, u[1] - z));
            if (d > bestD) { bestD = d; best = new int[]{x, z}; }
        }
        int[] spot = best;
        w.getChunkAtAsync(spot[0] >> 4, spot[1] >> 4).whenComplete((c, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (world != w) return;
            Material ground = err != null ? Material.STONE : w.getHighestBlockAt(spot[0], spot[1]).getType();
            boolean bad = ground == Material.WATER || ground == Material.LAVA || ground == Material.KELP || ground == Material.SEAGRASS
                    || ground == Material.TALL_SEAGRASS || ground == Material.MAGMA_BLOCK || ground == Material.POWDER_SNOW || ground == Material.CACTUS;
            if (bad && attempts > 0) findSpot(w, centre, radius, used, attempts - 1, ready);
            else ready.accept(spot);
        }));
    }

    private void updateScatterBar() {
        if (bar == null || phase != GamePhase.SCATTERING) return;
        int pct = toScatter <= 0 ? 100 : Math.min(100, scattered * 100 / toScatter);
        bar.name(Lang.text("bar.scatter", "percent", pct, "done", scattered, "total", toScatter));
        bar.progress(Math.max(0f, Math.min(1f, pct / 100f)));
    }

    private void stopScatter() {
        if (scatterTask != null) scatterTask.cancel();
        scatterTask = null;
    }

    /** Everyone is on the map: release them and start the clock. */
    private void release() {
        if (phase != GamePhase.SCATTERING || world == null) return;
        setPhase(GamePhase.PLAYING);
        tick = 0;
        gameTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        for (UUID id : alive) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            p.showTitle(Title.title(Lang.text("title.go"), Lang.text("title.go-sub")));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1f);
        }
        String who = solo() ? Lang.get("game.started-solo", "count", alive.size()) : Lang.get("game.started-teams", "count", aliveTeams().size());
        String heal = settings.get("final-heal") > 0 ? Lang.get("game.started-heal", "minutes", settings.get("final-heal")) : "";
        notifyGame(Lang.msg("game.started", "who", who, "heal", heal, "grace", settings.get("grace")));
        Bukkit.getPluginManager().callEvent(new UhcGameStartEvent(this));
        checkEnd();
    }

    private void prepare(Player p) {
        mark(p);
        p.getInventory().clear();
        p.setGameMode(GameMode.SURVIVAL);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setExp(0);
        p.setLevel(0);
        p.setFireTicks(0);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        if (bar != null) p.showBossBar(bar);
        giveBoard(p);
        Integer t = teamOf.get(p.getUniqueId());
        List<String> mates = new ArrayList<>();
        for (var e : teamOf.entrySet())
            if (e.getValue().equals(t) && !e.getKey().equals(p.getUniqueId())) mates.add(Bukkit.getOfflinePlayer(e.getKey()).getName());
        String sub = solo() ? Lang.get("title.solo") : mates.isEmpty() ? Lang.get("title.alone") : Lang.get("title.with", "players", String.join(", ", mates));
        p.showTitle(Title.title(Lang.text("title.game"), Text.of(sub)));
    }

    private void spectate(Player p) {
        if (world == null) return;
        UUID id = p.getUniqueId();
        inside.add(id);
        moving.add(id);
        p.teleportAsync(world.getSpawnLocation().add(0, 30, 0)).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            moving.remove(id);
            if (!p.isOnline() || world == null || !p.getWorld().equals(world)) return;
            p.getInventory().clear();
            p.setGameMode(GameMode.SPECTATOR);
            mark(p);
            if (bar != null) p.showBossBar(bar);
            giveBoard(p);
        }));
    }

    // ------------------------------------------------------------------ game loop

    private void tick() {
        if (phase != GamePhase.PLAYING || world == null) return;
        tick++;
        long grace = settings.get("grace") * 1200L;
        long closeAt = settings.get("duration") * 1200L / 2, end = settings.get("duration") * 1200L;
        long heal = settings.get("final-heal") * 1200L;
        if (!healed && heal > 0 && tick >= heal) {
            healed = true;
            for (UUID id : alive) {
                Player p = Bukkit.getPlayer(id);
                if (p == null) continue;
                var max = p.getAttribute(Attribute.MAX_HEALTH);
                p.setHealth(max == null ? 20 : max.getValue());
                p.setFoodLevel(20);
                p.setFireTicks(0);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
            }
            notifyGame(Lang.msg("game.final-heal"));
        }
        if (!pvp && tick >= grace) {
            pvp = true;
            world.setPVP(true);
            for (UUID id : alive) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1f);
            }
            notifyGame(Lang.msg("game.pvp-on"));
        }
        if (!borderManual && tick >= closeAt) advanceBorder(closeAt, end);
        if (tick % 10 == 0) { rescueFromBorder(); updateHealth(); }
        if (tick % 20 == 0) {
            updateBar(grace, closeAt, end);
            updateBoards(heal, grace, closeAt, end);
        }
    }

    /** Border phases: config list (border.phases) plus final-border; only the ones smaller than the current size. */
    private void computeBorderPhases() {
        borderPhases.clear();
        int current = settings.get("border");
        List<Integer> cfg = plugin.getConfig().getIntegerList("border.phases");
        if (cfg.isEmpty() && !plugin.getConfig().contains("border.phases")) cfg = List.of(1500, 1000, 500);
        List<Integer> all = new ArrayList<>(cfg);
        all.add(settings.get("final-border"));
        for (int side : all) {
            if (side >= current || side < 20) continue;
            borderPhases.add(side);
            current = side;
        }
        if (borderPhases.isEmpty()) borderPhases.add(Math.max(20, Math.min(settings.get("final-border"), settings.get("border"))));
    }

    /** Every phase lasts the same: first it waits (border.pause-percent) and then it closes slowly. */
    private void advanceBorder(long closeAt, long end) {
        int n = borderPhases.size();
        long seg = Math.max(20, (end - closeAt) / n);
        long t = tick - closeAt;
        int idx = (int) Math.min(n - 1, t / seg);
        long inPhase = t - idx * seg;
        long pause = (long) (seg * Math.max(0, Math.min(90, plugin.getConfig().getInt("border.pause-percent", 35))) / 100.0);
        if (idx != borderPhase) {
            borderPhase = idx;
            borderShrinking = false;
            borderClosing = true;
            notifyGame(Lang.msg("border.phase", "phase", idx + 1, "phases", n, "size", borderPhases.get(idx), "time", Text.clockTicks(Math.max(0, pause - inPhase))));
        }
        if (!borderShrinking && inPhase >= pause) {
            borderShrinking = true;
            int target = borderPhases.get(idx);
            long remaining = Math.max(20, (idx == n - 1 ? (end - tick) : (seg - inPhase)));
            world.getWorldBorder().setSize(target, remaining / 20);
            notifyGame(Lang.msg("border.shrinking", "size", target, "time", Text.clockTicks(remaining)));
        }
    }

    /** If the border reaches someone (caves too) it does no damage: they are lifted to the surface inside it. */
    private void rescueFromBorder() {
        var wb = world.getWorldBorder();
        double margin = 4;
        double half = wb.getSize() / 2.0;
        Location c = wb.getCenter();
        for (UUID id : new ArrayList<>(alive)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead() || !p.getWorld().equals(world)) continue;
            Location l = p.getLocation();
            if (wb.isInside(l) && Math.abs(l.getX() - c.getX()) < half - 1 && Math.abs(l.getZ() - c.getZ()) < half - 1) continue;
            double lim = Math.max(1, half - margin);
            double x = Math.max(c.getX() - lim, Math.min(c.getX() + lim, l.getX()));
            double z = Math.max(c.getZ() - lim, Math.min(c.getZ() + lim, l.getZ()));
            Location dest = safeSurface(x, z);
            if (dest == null) continue;
            dest.setYaw(l.getYaw());
            dest.setPitch(l.getPitch());
            p.teleport(dest);
            p.setFallDistance(0);
            p.sendActionBar(Lang.text("border.rescued"));
            p.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1f);
        }
    }

    private Location safeSurface(double x, double z) {
        for (int r = 0; r <= 6; r++)
            for (int dx = -r; dx <= r; dx++)
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int bx = (int) Math.floor(x) + dx, bz = (int) Math.floor(z) + dz;
                    Block top = world.getHighestBlockAt(bx, bz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                    Material t = top.getType();
                    if (t == Material.LAVA || t == Material.MAGMA_BLOCK || t == Material.CACTUS || t == Material.FIRE || t == Material.BEDROCK) continue;
                    return new Location(world, bx + 0.5, top.getY() + 1, bz + 0.5);
                }
        return null;
    }

    private void updateBar(long grace, long closeAt, long end) {
        if (bar == null) return;
        String t;
        float prog;
        if (!pvp) { t = Lang.get("bar.grace", "time", Text.clockTicks(grace - tick)); prog = (grace - tick) / (float) Math.max(1, grace); }
        else if (!borderClosing) { t = Lang.get("bar.pvp", "time", Text.clockTicks(closeAt - tick)); prog = (closeAt - tick) / (float) Math.max(1, closeAt - grace); }
        else { t = Lang.get("bar.border", "size", (int) world.getWorldBorder().getSize()); prog = (float) Math.max(0, (end - tick) / (double) Math.max(1, end - closeAt)); }
        String tail = solo() ? Lang.get("bar.alive", "alive", alive.size()) : Lang.get("bar.alive-teams", "alive", alive.size(), "teams", aliveTeams().size());
        bar.name(Text.of(t + tail));
        bar.progress(Math.max(0f, Math.min(1f, prog)));
    }

    // ------------------------------------------------------------------ end

    private void checkEnd() {
        if (phase != GamePhase.PLAYING) return;
        Set<Integer> teams = aliveTeams();
        boolean over = teams.isEmpty() || (teamsAtStart >= 2 && teams.size() <= 1);
        if (!over) return;
        setPhase(GamePhase.ENDING);
        String result;
        int winner = -1;
        List<UUID> winners = new ArrayList<>();
        if (teams.isEmpty()) result = Lang.get("end.nobody");
        else {
            winner = teams.iterator().next();
            winners.addAll(teamMembers(winner));
            List<String> names = new ArrayList<>();
            for (UUID id : winners) names.add(Bukkit.getOfflinePlayer(id).getName());
            result = solo() ? Lang.get("end.winner-solo", "players", String.join(", ", names))
                    : Lang.get("end.winner-team", "team", winner + 1, "players", String.join(", ", names));
        }
        UUID mvp = kills.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        String top = mvp == null ? "" : Lang.get("end.top-kills", "player", Bukkit.getOfflinePlayer(mvp).getName(), "kills", kills.get(mvp));
        Bukkit.broadcast(Lang.msg("end.broadcast", "result", result, "top", top));
        for (UUID id : inside) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.showTitle(Title.title(Lang.text("title.end"), Text.of(result)));
        }
        fireEnd(winner, winners, false);
        World ended = world;
        long delay = 20L * Math.max(3, plugin.getConfig().getInt("game.end-delay-seconds", 12));
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (world == ended && phase == GamePhase.ENDING) close(); }, delay);
    }

    private void fireEnd(int winner, List<UUID> winners, boolean cancelled) {
        if (endFired) return;
        endFired = true;
        List<UUID> played = phase == GamePhase.LOBBY || phase == GamePhase.GENERATING ? new ArrayList<>(registered) : new ArrayList<>(everPlayed);
        Bukkit.getPluginManager().callEvent(new UhcGameEndEvent(this, winner, winners, played, kills, cancelled));
    }

    private void close() {
        if (gameTask != null) gameTask.cancel();
        gameTask = null;
        stopScatter();
        picked.clear();
        if (watchTask != null) watchTask.cancel();
        watchTask = null;
        disconnectedAt.clear();
        lastPos.clear();
        savedInv.clear();
        World w = world;
        if (w != null) for (Player p : new ArrayList<>(w.getPlayers())) sendToLobby(p);
        for (UUID id : inside) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && bar != null) p.hideBossBar(bar);
        }
        removeBoards();
        host = null;
        registered.clear();
        alive.clear();
        inside.clear();
        teamOf.clear();
        bar = null;
        world = null;
        setPhase(GamePhase.IDLE);
        if (w != null) Bukkit.getScheduler().runTaskLater(plugin, () -> deleteWorld(w), 40L);
    }

    /** Plugin disabled: everyone out and the world unloaded (deleted on next start). */
    public void shutdown() {
        if (gameTask != null) gameTask.cancel();
        stopScatter();
        if (watchTask != null) watchTask.cancel();
        if (phase != GamePhase.IDLE) fireEnd(-1, List.of(), true);
        removeBoards();
        if (world == null) return;
        Location out = plugin.lobby();
        for (Player p : new ArrayList<>(world.getPlayers())) {
            if (bar != null) p.hideBossBar(bar);
            p.getInventory().clear();
            p.setGameMode(plugin.lobbyGameMode());
            unmark(p);
            moving.add(p.getUniqueId());
            p.teleport(out);
        }
        Bukkit.unloadWorld(world, false);
        world = null;
    }

    private void deleteWorld(World w) {
        for (Player p : w.getPlayers()) p.teleport(plugin.lobby());
        File folder = w.getWorldFolder();
        if (!Bukkit.unloadWorld(w, false)) {
            plugin.getLogger().warning("Could not unload " + w.getName() + "; it will be deleted on next start.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> WorldTemplates.deleteFolder(folder.toPath()));
    }

    /** Leftover game worlds from a crash or restart. */
    public void deleteLeftovers() {
        File[] fs = WorldTemplates.worldsFolder().listFiles((d, n) -> n.startsWith(WORLD_PREFIX));
        if (fs == null) return;
        for (File f : fs) if (Bukkit.getWorld(f.getName()) == null) WorldTemplates.deleteFolder(f.toPath());
    }

    // ------------------------------------------------------------------ sidebar

    private static String entry(int i) { return "§" + "0123456789abcdef".charAt(i) + "§r"; }

    /** Each player gets their own scoreboard: sidebar, hearts and team colours above heads. */
    private void giveBoard(Player p) {
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        if (plugin.getConfig().getBoolean("sidebar.enabled", true)) {
            var o = sb.registerNewObjective("openuhc", Criteria.DUMMY, Text.of(plugin.getConfig().getString("sidebar.title", "&6&lUHC")));
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            try { o.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank()); } catch (Throwable ignored) { }
            for (int i = 0; i < SIDEBAR_LINES; i++) sb.registerNewTeam("l" + i).addEntry(entry(i));
        }
        var hp = sb.registerNewObjective("openuhchp", Criteria.DUMMY, Text.of("&c❤"), RenderType.HEARTS);
        hp.setDisplaySlot(DisplaySlot.BELOW_NAME);
        if (!solo()) {
            Map<Integer, Team> ts = new HashMap<>();
            for (var e : teamOf.entrySet()) {
                int n = e.getValue();
                Team t = ts.computeIfAbsent(n, k -> {
                    Team x = sb.registerNewTeam("openuhc" + k);
                    NamedTextColor col = COLORS[k % COLORS.length];
                    x.color(col);
                    x.prefix(Component.text("[" + (k + 1) + "] ", col));
                    x.setCanSeeFriendlyInvisibles(true);
                    return x;
                });
                String name = Bukkit.getOfflinePlayer(e.getKey()).getName();
                if (name != null) t.addEntry(name);
            }
        }
        boards.put(p.getUniqueId(), sb);
        p.setScoreboard(sb);
    }

    private void updateHealth() {
        if (world == null || boards.isEmpty()) return;
        Map<String, Integer> hp = new HashMap<>();
        for (UUID id : alive) {
            Player v = Bukkit.getPlayer(id);
            if (v != null && v.getWorld().equals(world)) hp.put(v.getName(), (int) Math.ceil(v.getHealth() + v.getAbsorptionAmount()));
        }
        for (Scoreboard sb : boards.values()) {
            var o = sb.getObjective("openuhchp");
            if (o == null) continue;
            for (var en : hp.entrySet()) o.getScore(en.getKey()).setScore(en.getValue());
            for (String ent : new ArrayList<>(sb.getEntries()))
                if (!hp.containsKey(ent) && o.getScore(ent).isScoreSet() && !ent.startsWith("§")) sb.resetScores(ent);
        }
    }

    private void updateBoards(long heal, long grace, long closeAt, long end) {
        if (world == null || !plugin.getConfig().getBoolean("sidebar.enabled", true)) return;
        int border = (int) Math.round(world.getWorldBorder().getSize());
        String healTxt = heal <= 0 ? null : healed ? Lang.get("sidebar.done") : Text.clockTicks(heal - tick);
        String pvpTxt = pvp ? Lang.get("sidebar.pvp-active") : Text.clockTicks(grace - tick);
        String borderTxt = !borderClosing ? Lang.get("sidebar.border-closes", "time", Text.clockTicks(closeAt - tick))
                : borderManual ? Lang.get("sidebar.border-manual")
                : tick < end ? Lang.get("sidebar.border-phase", "phase", borderPhase + 1, "phases", borderPhases.size(),
                "size", borderPhase >= 0 && borderPhase < borderPhases.size() ? borderPhases.get(borderPhase) : settings.get("final-border"),
                "time", Text.clockTicks(end - tick))
                : Lang.get("sidebar.border-final");
        int teams = aliveTeams().size();
        String title = plugin.getConfig().getString("sidebar.title", "&6&lUHC");
        String footer = plugin.getConfig().getString("sidebar.footer", "");
        for (var en : new ArrayList<>(boards.entrySet())) {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null || !p.getWorld().equals(world)) continue;
            List<String> l = new ArrayList<>();
            l.add(Lang.get("sidebar.time", "time", Text.clockTicks(tick)));
            if (healTxt != null) l.add(Lang.get("sidebar.final-heal", "value", healTxt));
            l.add(Lang.get("sidebar.pvp", "value", pvpTxt));
            l.add("");
            l.add(Lang.get("sidebar.border", "size", border));
            l.add(borderTxt);
            l.add("");
            l.add(Lang.get("sidebar.alive", "alive", alive.size()));
            if (!solo()) l.add(Lang.get("sidebar.teams", "teams", teams));
            l.add(Lang.get("sidebar.kills", "kills", kills.getOrDefault(en.getKey(), 0)));
            Integer t = teamOf.get(en.getKey());
            if (!solo() && t != null) l.add(Lang.get("sidebar.your-team", "team", t + 1));
            if (!alive.contains(en.getKey())) l.add(Lang.get("sidebar.spectating"));
            if (footer != null && !footer.isEmpty()) { l.add(""); l.add(footer); }
            UhcSidebarEvent ev = new UhcSidebarEvent(this, p, title, l);
            Bukkit.getPluginManager().callEvent(ev);
            if (ev.isCancelled()) continue;
            Scoreboard sb = en.getValue();
            var o = sb.getObjective("openuhc");
            if (o == null) continue;
            o.displayName(Text.of(ev.title()));
            List<String> lines = ev.lines();
            for (int i = 0; i < SIDEBAR_LINES; i++) {
                String e = entry(i);
                if (i < lines.size()) {
                    Team team = sb.getTeam("l" + i);
                    if (team != null) team.prefix(Text.of(lines.get(i)));
                    o.getScore(e).setScore(SIDEBAR_LINES - i);
                } else sb.resetScores(e);
            }
        }
    }

    private void removeBoards() {
        Scoreboard main = Bukkit.getScoreboardManager().getMainScoreboard();
        for (UUID id : boards.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.setScoreboard(main);
        }
        boards.clear();
    }

    // ------------------------------------------------------------------ players leaving the game

    private void sendToLobby(Player p) {
        if (bar != null) p.hideBossBar(bar);
        if (boards.remove(p.getUniqueId()) != null) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        p.getInventory().clear();
        p.setFireTicks(0);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        if (p.isDead()) p.spigot().respawn();
        p.setGameMode(plugin.lobbyGameMode());
        p.setFlying(false);
        p.setFallDistance(0);
        unmark(p);
        UUID id = p.getUniqueId();
        moving.add(id);
        p.teleportAsync(plugin.lobby()).whenComplete((ok, err) -> Bukkit.getScheduler().runTaskLater(plugin, () -> moving.remove(id), 2L));
    }

    private void mark(Player p) {
        if (world != null) p.getPersistentDataContainer().set(playerKey, PersistentDataType.STRING, world.getName());
    }

    private void unmark(Player p) { p.getPersistentDataContainer().remove(playerKey); }

    /** Removes a player from the alive list and tells everyone. */
    private void eliminate(UUID id, UUID killer, UhcPlayerEliminatedEvent.Cause cause, java.util.function.Function<String, Component> message) {
        if (!alive.remove(id)) return;
        if (killer != null) kills.merge(killer, 1, Integer::sum);
        notifyGame(message.apply(remaining()));
        Bukkit.getPluginManager().callEvent(new UhcPlayerEliminatedEvent(this, id, killer, cause));
    }

    private String remaining() {
        return solo() ? Lang.get("death.remaining-solo", "count", alive.size()) : Lang.get("death.remaining-teams", "count", aliveTeams().size());
    }

    // ------------------------------------------------------------------ Bukkit events

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (world == null || !p.getWorld().equals(world)) return;
        e.setCancelled(false);
        e.setKeepInventory(false);
        if (!alive.contains(p.getUniqueId())) return;
        Player k = p.getKiller();
        if (k == null && pvp) {
            // fall, lava, fire... shortly after a hit: credited to the last attacker
            Long hit = lastHit.get(p.getUniqueId());
            UUID att = lastAttacker.get(p.getUniqueId());
            if (hit != null && att != null && System.currentTimeMillis() - hit < COMBAT_MS && alive.contains(att)) k = Bukkit.getPlayer(att);
        }
        lastAttacker.remove(p.getUniqueId());
        List<ItemStack> loot = new ArrayList<>();
        for (ItemStack it : e.getDrops()) if (it != null && !it.getType().isAir()) loot.add(it);
        e.getDrops().clear();
        if (plugin.getConfig().getBoolean("game.death-chest", true)) DeathChest.place(p.getLocation(), loot, DeathChest.headOf(p));
        else { for (ItemStack it : loot) world.dropItemNaturally(p.getLocation(), it); world.dropItemNaturally(p.getLocation(), DeathChest.headOf(p)); }
        UUID killerId = k == null ? null : k.getUniqueId();
        String killerName = k == null ? null : k.getName();
        eliminate(p.getUniqueId(), killerId, UhcPlayerEliminatedEvent.Cause.DEATH, rem -> killerName != null
                ? Lang.msg("death.killed", "player", p.getName(), "killer", killerName, "remaining", rem)
                : Lang.msg("death.died", "player", p.getName(), "remaining", rem));
        world.strikeLightningEffect(p.getLocation());
        checkEnd();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (world == null || (!inside.contains(p.getUniqueId()) && !p.getWorld().equals(world))) return;
        inside.add(p.getUniqueId());
        Location l = p.getLastDeathLocation();
        e.setRespawnLocation(l != null && l.getWorld() != null && l.getWorld().equals(world) ? l.clone().add(0, 5, 0) : world.getSpawnLocation());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && world != null && p.getWorld().equals(world)) p.setGameMode(GameMode.SPECTATOR);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (phase == GamePhase.LOBBY) {
            if (id.equals(host)) cancel(Lang.get("reason.host-quit"));
            else { registered.remove(id); picked.remove(id); }
            return;
        }
        if (!inside.contains(id)) return;
        boards.remove(id);
        if (alive.contains(id) && (phase == GamePhase.PLAYING || phase == GamePhase.SCATTERING) && world != null) {
            Long hit = lastHit.get(id);
            boolean inCombat = hit != null && System.currentTimeMillis() - hit < COMBAT_MS && pvp;
            int wait = plugin.getConfig().getInt("game.reconnect-seconds", 180);
            if (!inCombat && wait > 0) {
                // keep their place and items; if they do not come back in time they are out and drop everything
                disconnectedAt.put(id, System.currentTimeMillis());
                lastPos.put(id, p.getLocation());
                ItemStack[] cont = p.getInventory().getContents();
                ItemStack[] copy = new ItemStack[cont.length];
                for (int i = 0; i < cont.length; i++) copy[i] = cont[i] == null ? null : cont[i].clone();
                savedInv.put(id, copy);
                notifyGame(Lang.msg("reconnect.left", "player", p.getName(), "time", Text.clockTicks(wait * 20L)));
                return;
            }
            // left during combat: counts as a death
            inside.remove(id);
            if (p.getWorld().equals(world)) {
                List<ItemStack> loot = new ArrayList<>();
                for (ItemStack it : p.getInventory().getContents()) if (it != null && !it.getType().isAir()) loot.add(it);
                DeathChest.place(p.getLocation(), loot, DeathChest.headOf(p));
            }
            p.getInventory().clear();
            unmark(p);
            eliminate(id, lastAttacker.get(id), UhcPlayerEliminatedEvent.Cause.COMBAT_LOG, rem -> Lang.msg("death.combat-log", "remaining", rem, "player", p.getName()));
            checkEnd();
            return;
        }
        // spectator or dead: out of the game
        inside.remove(id);
        p.getInventory().clear();
        p.setGameMode(plugin.lobbyGameMode());
        unmark(p);
        moving.add(id);
        p.teleport(plugin.lobby());
        moving.remove(id);
    }

    /** On join: back to their game, or cleaned up if they were left in a game that no longer exists. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (disconnectedAt.containsKey(id) && (phase == GamePhase.PLAYING || phase == GamePhase.SCATTERING) && world != null) { reconnect(p); return; }
        String mark = p.getPersistentDataContainer().get(playerKey, PersistentDataType.STRING);
        if (mark == null && !isUhcWorldName(p.getWorld())) return;
        if (world != null && p.getWorld().equals(world) && inside.contains(id)) return;
        unmark(p);
        p.getInventory().clear();
        p.setFireTicks(0);
        for (PotionEffect ef : p.getActivePotionEffects()) p.removePotionEffect(ef.getType());
        p.setGameMode(plugin.lobbyGameMode());
        p.setFlying(false);
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        moving.add(id);
        p.teleport(plugin.lobby());
        moving.remove(id);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.sendMessage(Lang.msg("reconnect.game-over"));
        }, 20L);
    }

    private void reconnect(Player p) {
        UUID id = p.getUniqueId();
        disconnectedAt.remove(id);
        savedInv.remove(id);
        Location l = lastPos.remove(id);
        World w = world;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || world != w) return;
            Runnable ready = () -> {
                if (!p.isOnline() || world != w) return;
                if (p.getGameMode() != GameMode.SURVIVAL) p.setGameMode(GameMode.SURVIVAL);
                mark(p);
                if (bar != null) p.showBossBar(bar);
                giveBoard(p);
                notifyGame(Lang.msg("reconnect.back", "player", p.getName()));
            };
            if (p.getWorld().equals(w)) { ready.run(); return; }
            moving.add(id);
            if (l != null && w.equals(l.getWorld())) {
                p.teleportAsync(l).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> { moving.remove(id); ready.run(); }));
                return;
            }
            // never reached the map (left during the scatter): new spot
            var border = w.getWorldBorder();
            findSpot(w, border.getCenter(), Math.max(16, (int) (border.getSize() * 0.35)), new ArrayList<>(), 8, spot ->
                    p.teleportAsync(new Location(w, spot[0] + 0.5, w.getHighestBlockYAt(spot[0], spot[1]) + 1, spot[1] + 0.5))
                            .whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                                moving.remove(id);
                                if (p.isOnline() && p.getWorld().equals(w)) prepare(p);
                                ready.run();
                            })));
        }, 3L);
    }

    /** Every second: disconnected players who did not return, and nobody without a life playing in survival. */
    private void watch() {
        if (world == null || (phase != GamePhase.PLAYING && phase != GamePhase.SCATTERING)) return;
        long now = System.currentTimeMillis();
        long limit = plugin.getConfig().getInt("game.reconnect-seconds", 180) * 1000L;
        for (var en : new ArrayList<>(disconnectedAt.entrySet())) {
            if (now - en.getValue() < limit) continue;
            UUID id = en.getKey();
            disconnectedAt.remove(id);
            inside.remove(id);
            Location l = lastPos.remove(id);
            ItemStack[] items = savedInv.remove(id);
            var off = Bukkit.getOfflinePlayer(id);
            if (l != null && world.equals(l.getWorld())) {
                List<ItemStack> loot = new ArrayList<>();
                if (items != null) for (ItemStack it : items) if (it != null && !it.getType().isAir()) loot.add(it);
                DeathChest.place(l, loot, DeathChest.headOf(off));
                world.strikeLightningEffect(l);
            }
            eliminate(id, null, UhcPlayerEliminatedEvent.Cause.DISCONNECT_TIMEOUT, rem -> Lang.msg("death.timeout", "remaining", rem, "player", String.valueOf(off.getName())));
            checkEnd();
            if (world == null) return;
        }
        // anyone on the map who is not alive is a spectator (died elsewhere, came in another way...)
        for (Player p : world.getPlayers()) {
            UUID id = p.getUniqueId();
            if (alive.contains(id) || moving.contains(id) || p.isDead()) continue;
            if (p.getGameMode() == GameMode.CREATIVE && p.hasPermission(PERM_ADMIN)) continue;
            if (p.getGameMode() != GameMode.SPECTATOR) {
                p.getInventory().clear();
                p.setGameMode(GameMode.SPECTATOR);
            }
            if (inside.add(id) || !boards.containsKey(id)) {
                mark(p);
                if (bar != null) p.showBossBar(bar);
                giveBoard(p);
            }
        }
    }

    /** Left the UHC map in any way: everything from the game is cleaned. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangeWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (!isUhcWorldName(e.getFrom())) return;
        UUID id = p.getUniqueId();
        if (bar != null) p.hideBossBar(bar);
        if (boards.remove(id) != null) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        unmark(p);
        if (moving.contains(id)) return; // the game moved them itself
        if (alive.contains(id)) {
            eliminate(id, null, UhcPlayerEliminatedEvent.Cause.LEFT, rem -> Lang.msg("death.left-map", "remaining", rem, "player", p.getName()));
            checkEnd();
        }
        inside.remove(id);
        p.getInventory().clear();
        if (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.SURVIVAL) p.setGameMode(plugin.lobbyGameMode());
    }

    /** No Nether: portals in the UHC world would lead to the server's Nether. */
    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (!isUhcWorldName(e.getFrom().getWorld()) || plugin.getConfig().getBoolean("world.allow-nether", false)) return;
        e.setCancelled(true);
        e.getPlayer().sendActionBar(Lang.text("game.no-nether"));
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent e) {
        if (isUhcWorldName(e.getFrom().getWorld()) && !plugin.getConfig().getBoolean("world.allow-nether", false)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        // alive players cannot leave with other plugins' commands (/spawn, /lobby...): only with /uhc leave
        if (world != null && e.getFrom().getWorld().equals(world) && !e.getTo().getWorld().equals(world)
                && alive.contains(p.getUniqueId()) && !moving.contains(p.getUniqueId())
                && (phase == GamePhase.PLAYING || phase == GamePhase.SCATTERING)) {
            e.setCancelled(true);
            p.sendMessage(Lang.msg("game.use-leave"));
            return;
        }
        if (!isUhcWorldName(e.getTo().getWorld()) || isUhcWorldName(e.getFrom().getWorld())) return;
        if (moving.contains(p.getUniqueId()) || inside.contains(p.getUniqueId()) || p.hasPermission(PERM_ADMIN)) return;
        e.setCancelled(true);
    }

    /** While teams are being scattered nobody moves (they can still look around). */
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (phase != GamePhase.SCATTERING || world == null || !e.getPlayer().getWorld().equals(world)) return;
        Location from = e.getFrom(), to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ()) return;
        if (!alive.contains(e.getPlayer().getUniqueId())) return;
        Location l = from.clone();
        l.setYaw(to.getYaw());
        l.setPitch(to.getPitch());
        e.setTo(l);
    }

    /** No friendly fire (arrows included) and combat tracking. */
    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v) || !isGameWorld(v.getWorld())) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Entity s) d = s;
        if (d instanceof Player a && !a.equals(v)) {
            Integer ta = teamOf.get(a.getUniqueId()), tv = teamOf.get(v.getUniqueId());
            if (ta != null && ta.equals(tv)) { e.setCancelled(true); return; }
            long now = System.currentTimeMillis();
            lastHit.put(v.getUniqueId(), now);
            lastHit.put(a.getUniqueId(), now);
            lastAttacker.put(v.getUniqueId(), a.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && phase == GamePhase.SCATTERING && isMapWorld(p.getWorld())) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ host / admin tools

    /** Revives an eliminated player: back in their team, where they died (or next to a teammate). */
    public void revive(CommandSender who, Player o) {
        if (phase != GamePhase.PLAYING || world == null) { who.sendMessage(Lang.msg("game.none-running")); return; }
        UUID id = o.getUniqueId();
        if (alive.contains(id)) { who.sendMessage(Lang.msg("revive.still-alive", "player", o.getName())); return; }
        if (!inside.contains(id) || !o.getWorld().equals(world)) {
            Integer prev = teamOf.get(id);
            add(who, o, prev == null ? -1 : prev);
            return;
        }
        Location l = o.getLastDeathLocation();
        if (l == null || l.getWorld() == null || !l.getWorld().equals(world) || !world.getWorldBorder().isInside(l)) l = null;
        if (l == null) {
            Integer t = teamOf.get(id);
            for (UUID v : alive) if (t != null && t.equals(teamOf.get(v))) { Player c = Bukkit.getPlayer(v); if (c != null) { l = c.getLocation(); break; } }
        }
        if (l == null) l = world.getHighestBlockAt(world.getWorldBorder().getCenter()).getLocation().add(0.5, 1, 0.5);
        alive.add(id);
        teamOf.putIfAbsent(id, 0);
        final Location dest = l.clone().add(0, 1, 0);
        moving.add(id);
        o.teleportAsync(dest).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            moving.remove(id);
            if (!o.isOnline() || world == null || !o.getWorld().equals(world)) { alive.remove(id); return; }
            mark(o);
            o.setGameMode(GameMode.SURVIVAL);
            var max = o.getAttribute(Attribute.MAX_HEALTH);
            o.setHealth(max == null ? 20 : max.getValue());
            o.setFoodLevel(20);
            o.setSaturation(5);
            o.setFireTicks(0);
            o.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 8, 4));
            o.playSound(o.getLocation(), Sound.ITEM_TOTEM_USE, 1f, 1f);
        }));
        notifyGame(Lang.msg("revive.done", "player", o.getName(), "by", who.getName()));
    }

    /** Changes the border now: side and seconds (0 = instantly). From then on the automatic phases stop. */
    public void setBorder(CommandSender who, int side, int seconds) {
        if (phase != GamePhase.PLAYING || world == null) { who.sendMessage(Lang.msg("game.none-running")); return; }
        side = Math.max(20, Math.min(30000, side));
        world.getWorldBorder().setSize(side, Math.max(0, seconds));
        borderClosing = true;
        borderManual = true;
        notifyGame(Lang.msg("border.manual", "size", side, "seconds", seconds, "by", who.getName()));
    }

    /** One line with the current settings. */
    public String summary() {
        List<String> on = new ArrayList<>();
        for (String k : Settings.SCENARIOS.keySet()) if (settings.on(k)) on.add(Lang.get("scenario-names." + k));
        int t = settings.get("team");
        String mode = t <= 1 ? Lang.get("mode.solo") : Lang.get("mode.teams", "size", t);
        return Lang.get("settings.summary", "mode", mode, "border", settings.get("border"), "duration", settings.get("duration"),
                "grace", settings.get("grace"), "heal", settings.get("final-heal"), "scenarios", on.isEmpty() ? "-" : String.join(", ", on));
    }

    // ------------------------------------------------------------------ messages

    /** Sends to everyone signed up or inside the game. */
    public void notifyGame(Component c) {
        Set<UUID> to = new LinkedHashSet<>(registered);
        to.addAll(inside);
        for (UUID id : to) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(c);
        }
    }
}
