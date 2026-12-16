package com.akipvp.uhc.scenario;

import com.akipvp.uhc.game.Game;
import com.akipvp.uhc.util.Lang;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Built-in scenarios and world tweaks of the UHC world: CutClean, Timber, Hasty Boys, Fireless, NoFall,
 * Double Ores, No Diamonds, extra ores, faster leaves and apples, fewer mobs and limited potions.
 */
public final class Scenarios implements Listener {

    private static final Set<Material> STONES = Set.of(Material.STONE, Material.DEEPSLATE, Material.TUFF, Material.ANDESITE,
            Material.DIORITE, Material.GRANITE);
    private static final Set<Material> CANE_SOIL = Set.of(Material.GRASS_BLOCK, Material.DIRT, Material.SAND, Material.RED_SAND,
            Material.PODZOL, Material.COARSE_DIRT, Material.MUD, Material.ROOTED_DIRT);
    /** Potions that can come out of a brewing stand in UHC (no Nether, so nothing else). */
    private static final Set<PotionType> ALLOWED_POTIONS = Set.of(PotionType.WATER, PotionType.AWKWARD, PotionType.MUNDANE,
            PotionType.THICK, PotionType.STRENGTH, PotionType.SWIFTNESS, PotionType.HEALING, PotionType.STRONG_HEALING,
            PotionType.FIRE_RESISTANCE);

    private final JavaPlugin plugin;
    private final Game game;
    private final Random rnd = new Random();
    private final NamespacedKey chunkKey;

    public Scenarios(JavaPlugin plugin, Game game) {
        this.plugin = plugin;
        this.game = game;
        this.chunkKey = new NamespacedKey(plugin, "extra_ores");
    }

    private boolean on(String k) { return game.settings().on(k); }

    // ------------------------------------------------------------------ damage

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !game.isGameWorld(p.getWorld())) return;
        switch (e.getCause()) {
            case FALL -> { if (on("nofall")) e.setCancelled(true); }
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> {
                if (on("fireless")) { e.setCancelled(true); p.setFireTicks(0); }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ blocks

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!game.isGameWorld(b.getWorld())) return;
        Material m = b.getType();
        if (Tag.LEAVES.isTagged(m)) { leafExtras(b.getLocation()); return; }
        if (Tag.LOGS.isTagged(m)) {
            List<Location> logs = new ArrayList<>();
            logs.add(b.getLocation());
            if (on("timber")) logs.addAll(fellTree(b, e.getPlayer()));
            fastLeaves(logs);
            return;
        }
        ItemStack hand = e.getPlayer().getInventory().getItemInMainHand();
        if (hand.containsEnchantment(Enchantment.SILK_TOUCH)) return;
        Material drop = null;
        int xp = 0;
        boolean dbl = on("double-ores"), cut = on("cutclean");
        if (m == Material.DIAMOND_ORE || m == Material.DEEPSLATE_DIAMOND_ORE) {
            if (on("no-diamonds")) { e.setDropItems(false); e.setExpToDrop(4); return; }
            if (dbl) drop = Material.DIAMOND;
        } else if (cut || dbl) {
            if (m == Material.IRON_ORE || m == Material.DEEPSLATE_IRON_ORE) { drop = cut ? Material.IRON_INGOT : Material.RAW_IRON; xp = 1; }
            else if (m == Material.GOLD_ORE || m == Material.DEEPSLATE_GOLD_ORE) { drop = cut ? Material.GOLD_INGOT : Material.RAW_GOLD; xp = 2; }
            else if (m == Material.COPPER_ORE || m == Material.DEEPSLATE_COPPER_ORE) { drop = cut ? Material.COPPER_INGOT : Material.RAW_COPPER; xp = 1; }
            else if (dbl && (m == Material.COAL_ORE || m == Material.DEEPSLATE_COAL_ORE)) drop = Material.COAL;
            else if (dbl && (m == Material.EMERALD_ORE || m == Material.DEEPSLATE_EMERALD_ORE)) drop = Material.EMERALD;
        }
        if (drop == null) return;
        // only when the tool can mine it (vanilla drops nothing otherwise)
        if (b.getDrops(hand, e.getPlayer()).isEmpty()) return;
        e.setDropItems(false);
        b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), new ItemStack(drop, dbl ? 2 : 1));
        if (xp > 0) e.setExpToDrop(e.getExpToDrop() + xp);
    }

    /** Timber: the whole tree falls (connected logs up and sideways, up to 200). */
    private List<Location> fellTree(Block start, Player p) {
        List<Location> broken = new ArrayList<>();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        Set<Block> seen = new HashSet<>();
        queue.add(start);
        seen.add(start);
        int n = 0;
        while (!queue.isEmpty() && n < 200) {
            Block b = queue.poll();
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = 0; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        Block o = b.getRelative(dx, dy, dz);
                        if (seen.add(o) && Tag.LOGS.isTagged(o.getType())) {
                            queue.add(o);
                            if (!o.equals(start)) { broken.add(o.getLocation()); o.breakNaturally(p.getInventory().getItemInMainHand()); n++; }
                        }
                    }
        }
        return broken;
    }

    /** Apples from leaves: higher chance than vanilla. */
    private void leafExtras(Location l) {
        double chance = plugin.getConfig().getDouble("world.apple-rate-percent", 4.0) / 100.0;
        if (rnd.nextDouble() < chance) l.getWorld().dropItemNaturally(l.clone().add(0.5, 0.5, 0.5), new ItemStack(Material.APPLE));
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent e) {
        if (game.isGameWorld(e.getBlock().getWorld())) leafExtras(e.getBlock().getLocation());
    }

    /** After cutting a tree its loose leaves fall right away instead of taking minutes. */
    private void fastLeaves(List<Location> logs) {
        if (!plugin.getConfig().getBoolean("world.fast-leaf-decay", true) || logs.isEmpty()) return;
        World w = logs.get(0).getWorld();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!game.isGameWorld(w)) return;
            Set<Block> seen = new HashSet<>();
            int fallen = 0;
            Location last = null;
            for (Location t : logs)
                for (int dx = -4; dx <= 4; dx++)
                    for (int dy = -2; dy <= 5; dy++)
                        for (int dz = -4; dz <= 4; dz++) {
                            Block h = t.getBlock().getRelative(dx, dy, dz);
                            if (!seen.add(h) || !Tag.LEAVES.isTagged(h.getType())) continue;
                            if (!(h.getBlockData() instanceof Leaves lv) || lv.isPersistent() || lv.getDistance() < 7) continue;
                            leafExtras(h.getLocation());
                            h.breakNaturally();
                            fallen++;
                            last = h.getLocation();
                        }
            int cane = plugin.getConfig().getInt("world.sugar-cane-per-tree", 1);
            if (fallen >= 8 && cane > 0 && last != null) w.dropItemNaturally(last.add(0.5, 0.5, 0.5), new ItemStack(Material.SUGAR_CANE, cane));
        }, 40L);
    }

    // ------------------------------------------------------------------ mobs and food

    /** Fewer mobs: almost no hostiles on the surface, a cap of animals per chunk. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!game.isGameWorld(e.getLocation().getWorld())) return;
        var r = e.getSpawnReason();
        if (r != CreatureSpawnEvent.SpawnReason.NATURAL && r != CreatureSpawnEvent.SpawnReason.CHUNK_GEN) return;
        var ent = e.getEntity();
        var l = e.getLocation();
        if (ent instanceof Monster || ent instanceof Slime || ent instanceof Phantom) {
            boolean surface = l.getBlockY() >= l.getWorld().getHighestBlockYAt(l) - 2;
            double keep = surface ? plugin.getConfig().getDouble("world.surface-monster-chance", 0.03)
                    : plugin.getConfig().getDouble("world.cave-monster-chance", 0.35);
            if (ThreadLocalRandom.current().nextDouble() >= keep) e.setCancelled(true);
            return;
        }
        if (ent instanceof Animals) {
            int n = 0;
            for (Entity x : l.getChunk().getEntities()) if (x instanceof Animals) n++;
            if (n >= plugin.getConfig().getInt("world.max-animals-per-chunk", 4)) e.setCancelled(true);
        }
    }

    /** CutClean: cooked food from animals. */
    @EventHandler
    public void onAnimalDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player || !game.isGameWorld(e.getEntity().getWorld()) || !on("cutclean")) return;
        for (int i = 0; i < e.getDrops().size(); i++) {
            ItemStack it = e.getDrops().get(i);
            Material c = switch (it.getType()) {
                case BEEF -> Material.COOKED_BEEF;
                case PORKCHOP -> Material.COOKED_PORKCHOP;
                case CHICKEN -> Material.COOKED_CHICKEN;
                case MUTTON -> Material.COOKED_MUTTON;
                case RABBIT -> Material.COOKED_RABBIT;
                case COD -> Material.COOKED_COD;
                case SALMON -> Material.COOKED_SALMON;
                default -> null;
            };
            if (c != null) e.getDrops().set(i, new ItemStack(c, it.getAmount()));
        }
    }

    /** Hasty Boys: tools come with Efficiency III and Unbreaking III. */
    @EventHandler(ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !game.isGameWorld(p.getWorld()) || !on("hasty")) return;
        ItemStack r = e.getCurrentItem();
        if (r == null) return;
        Material m = r.getType();
        if (!(Tag.ITEMS_PICKAXES.isTagged(m) || Tag.ITEMS_AXES.isTagged(m) || Tag.ITEMS_SHOVELS.isTagged(m))) return;
        ItemStack n = r.clone();
        ItemMeta meta = n.getItemMeta();
        meta.addEnchant(Enchantment.EFFICIENCY, 3, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        n.setItemMeta(meta);
        e.setCurrentItem(n);
    }

    /** A forbidden potion (Strength II, long, poison...) is not brewed: the bottle stays as it was. */
    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        if (!game.isGameWorld(e.getBlock().getWorld())) return;
        List<ItemStack> res = e.getResults();
        boolean removed = false;
        for (int i = 0; i < res.size() && i < 3; i++) {
            ItemStack r = res.get(i);
            if (r == null || !(r.getItemMeta() instanceof PotionMeta pm)) continue;
            PotionType type = pm.getBasePotionType();
            if (on("potions") && type != null && ALLOWED_POTIONS.contains(type)) continue;
            ItemStack before = e.getContents().getItem(i);
            res.set(i, before == null ? new ItemStack(Material.AIR) : before.clone());
            removed = true;
        }
        if (!removed) return;
        for (Player p : e.getBlock().getWorld().getPlayers())
            if (p.getLocation().distanceSquared(e.getBlock().getLocation()) < 100)
                p.sendActionBar(Lang.text(on("potions") ? "scenario.potion-not-allowed" : "scenario.no-potions"));
    }

    // ------------------------------------------------------------------ extra ores

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        // next tick and never outside this chunk: touching a neighbour chunk here would load (and generate) it,
        // which would call this again, in a chain that can take the server down
        if (!game.isMapWorld(e.getWorld())) return;
        Chunk c = e.getChunk();
        Bukkit.getScheduler().runTask(plugin, () -> { if (c.isLoaded() && game.isMapWorld(c.getWorld())) enrich(c); });
    }

    /** Adds ore veins (mostly on cave walls, so they are visible) and some sugar cane next to water. Once per chunk. */
    public void enrich(Chunk c) {
        int level = game.settings().get("extra-ores");
        if (level <= 0) return;
        var pdc = c.getPersistentDataContainer();
        if (pdc.has(chunkKey, PersistentDataType.BYTE)) return;
        pdc.set(chunkKey, PersistentDataType.BYTE, (byte) 1);
        World w = c.getWorld();
        int min = w.getMinHeight() + 2;
        veins(c, level * 2.0, Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE, 0, 100, 4, 8);
        veins(c, level * 3.0, Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE, -24, 72, 3, 6);
        veins(c, level * 1.0, Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE, Math.max(min, -60), 32, 2, 5);
        veins(c, level * 0.6, Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE, Math.max(min, -60), 16, 2, 4);
        veins(c, level * 0.7, Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE, Math.max(min, -60), 16, 3, 6);
        veins(c, level * 0.5, Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE, -32, 32, 3, 5);
        int placed = 0;
        for (int i = 0; i < 24 && placed < level; i++) {
            int x = 1 + rnd.nextInt(14), z = 1 + rnd.nextInt(14);
            Block top = c.getBlock(x, 0, z);
            top = w.getHighestBlockAt(top.getX(), top.getZ());
            if (!CANE_SOIL.contains(top.getType()) || !top.getRelative(BlockFace.UP).getType().isAir()) continue;
            boolean water = false;
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST})
                if (top.getRelative(f).getType() == Material.WATER) { water = true; break; }
            if (!water) continue;
            int height = 2 + rnd.nextInt(2);
            for (int y = 1; y <= height; y++) {
                Block b = top.getRelative(0, y, 0);
                if (!b.getType().isAir()) break;
                b.setType(Material.SUGAR_CANE, false);
            }
            placed++;
        }
    }

    private void veins(Chunk c, double mean, Material ore, Material deepOre, int yMin, int yMax, int sMin, int sMax) {
        World w = c.getWorld();
        yMin = Math.max(yMin, w.getMinHeight() + 1);
        yMax = Math.min(yMax, w.getMaxHeight() - 1);
        if (yMax <= yMin) return;
        int n = (int) mean + (rnd.nextDouble() < mean - (int) mean ? 1 : 0);
        for (int v = 0; v < n; v++) {
            Block start = null;
            for (int t = 0; t < 10; t++) {
                Block b = c.getBlock(1 + rnd.nextInt(14), yMin + rnd.nextInt(yMax - yMin), 1 + rnd.nextInt(14));
                if (!STONES.contains(b.getType())) continue;
                start = b;
                if (touchesAir(b)) break; // cave wall: visible
            }
            if (start == null) continue;
            int size = sMin + rnd.nextInt(sMax - sMin + 1);
            Block b = start;
            for (int k = 0; k < size; k++) {
                if (STONES.contains(b.getType()))
                    b.setType(b.getType() == Material.DEEPSLATE || b.getType() == Material.TUFF || b.getY() < 0 ? deepOre : ore, false);
                Block next = b.getRelative(rnd.nextInt(3) - 1, rnd.nextInt(3) - 1, rnd.nextInt(3) - 1);
                if (next.getX() >> 4 == c.getX() && next.getZ() >> 4 == c.getZ() && next.getY() > w.getMinHeight() && next.getY() < w.getMaxHeight() - 1) b = next;
            }
        }
    }

    private static boolean touchesAir(Block b) {
        int cx = b.getX() >> 4, cz = b.getZ() >> 4;
        for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block o = b.getRelative(f);
            if (o.getX() >> 4 != cx || o.getZ() >> 4 != cz) continue; // never look at the neighbour chunk (it would load it)
            if (o.getType().isAir()) return true;
        }
        return false;
    }
}
