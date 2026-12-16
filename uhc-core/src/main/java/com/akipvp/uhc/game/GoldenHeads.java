package com.akipvp.uhc.game;

import com.akipvp.uhc.util.Lang;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Golden heads: 8 gold ingots around a player head. Right click to eat (Regeneration II and Absorption).
 * Only craftable and edible inside the UHC world. Player heads cannot be placed there.
 */
public final class GoldenHeads implements Listener {

    private final JavaPlugin plugin;
    private final Game game;
    private final NamespacedKey itemKey, recipeKey;

    public GoldenHeads(JavaPlugin plugin, Game game) {
        this.plugin = plugin;
        this.game = game;
        this.itemKey = new NamespacedKey(plugin, "golden_head");
        this.recipeKey = new NamespacedKey(plugin, "golden_head_recipe");
        registerRecipe();
    }

    private void registerRecipe() {
        try {
            Bukkit.removeRecipe(recipeKey);
            var r = new ShapedRecipe(recipeKey, create(null));
            r.shape("GGG", "GHG", "GGG");
            r.setIngredient('G', Material.GOLD_INGOT);
            r.setIngredient('H', new RecipeChoice.MaterialChoice(Material.PLAYER_HEAD));
            Bukkit.addRecipe(r);
        } catch (Throwable t) {
            plugin.getLogger().warning("Could not register the golden head recipe: " + t.getMessage());
        }
    }

    public void unregister() {
        try { Bukkit.removeRecipe(recipeKey); } catch (Throwable ignored) { }
    }

    /** Golden head item; keeps the face of the head used to craft it. */
    public ItemStack create(OfflinePlayer of) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta m = (SkullMeta) it.getItemMeta();
        if (of != null) m.setOwningPlayer(of);
        m.displayName(Lang.text("golden-head.name"));
        m.lore(com.akipvp.uhc.util.Text.lore(Lang.list("golden-head.lore")));
        m.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public boolean isGolden(ItemStack it) {
        return it != null && it.getType() == Material.PLAYER_HEAD && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !e.getAction().isRightClick()) return;
        Player p = e.getPlayer();
        if (!game.isGameWorld(p.getWorld()) || !game.isAlive(p.getUniqueId())) return;
        ItemStack it = p.getInventory().getItemInMainHand();
        if (it.getType() != Material.PLAYER_HEAD) return;
        e.setCancelled(true);
        if (!isGolden(it)) { p.sendActionBar(Lang.text("golden-head.hint")); return; }
        if (p.hasCooldown(Material.PLAYER_HEAD)) return;
        it.setAmount(it.getAmount() - 1);
        var c = plugin.getConfig();
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * c.getInt("golden-head.regen-seconds", 8),
                Math.max(0, c.getInt("golden-head.regen-level", 2) - 1)));
        p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 20 * c.getInt("golden-head.absorption-seconds", 120), 0));
        p.setCooldown(Material.PLAYER_HEAD, Math.max(0, c.getInt("golden-head.cooldown-ticks", 100)));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_BURP, 1f, 1f);
        p.sendActionBar(Lang.text("golden-head.eaten"));
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent e) {
        if (!(e.getRecipe() instanceof Keyed k) || !k.getKey().equals(recipeKey)) return;
        if (!game.isGameWorld(e.getView().getPlayer().getWorld())) { e.getInventory().setResult(null); return; }
        ItemStack centre = e.getInventory().getMatrix()[4];
        OfflinePlayer of = null;
        if (centre != null && centre.getItemMeta() instanceof SkullMeta sm) of = sm.getOwningPlayer();
        e.getInventory().setResult(create(of));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (game.isGameWorld(e.getBlock().getWorld()) && e.getItemInHand().getType() == Material.PLAYER_HEAD) e.setCancelled(true);
    }
}
