package com.akipvp.uhc.game;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Skull;
import org.bukkit.block.data.type.Chest;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;

/** Instead of dropping the loot, a dead player leaves a chest (double if needed) with their head on top. */
public final class DeathChest {

    private DeathChest() {}

    public static ItemStack headOf(OfflinePlayer p) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta m = (SkullMeta) it.getItemMeta();
        m.setOwningPlayer(p);
        it.setItemMeta(m);
        return it;
    }

    public static void place(Location where, List<ItemStack> loot, ItemStack head) {
        World world = where.getWorld();
        Location base = findSpot(where);
        if (base == null) {
            for (ItemStack it : loot) world.dropItemNaturally(where, it);
            world.dropItemNaturally(where, head);
            return;
        }
        Block b1 = base.getBlock();
        Block b2 = null;
        if (loot.size() > 27) {
            for (BlockFace f : new BlockFace[]{BlockFace.EAST, BlockFace.WEST, BlockFace.SOUTH, BlockFace.NORTH}) {
                Block o = b1.getRelative(f);
                if (free(o)) { b2 = o; break; }
            }
        }
        b1.setType(Material.CHEST, false);
        if (b2 != null) {
            b2.setType(Material.CHEST, false);
            Chest d1 = (Chest) b1.getBlockData();
            Chest d2 = (Chest) b2.getBlockData();
            BlockFace f = b1.getFace(b2);
            // two chests side by side: both face the perpendicular side
            BlockFace facing = (f == BlockFace.EAST || f == BlockFace.WEST) ? BlockFace.SOUTH : BlockFace.EAST;
            d1.setFacing(facing);
            d2.setFacing(facing);
            boolean secondOnRight = (facing == BlockFace.SOUTH) ? f == BlockFace.WEST : f == BlockFace.SOUTH;
            d1.setType(secondOnRight ? Chest.Type.LEFT : Chest.Type.RIGHT);
            d2.setType(secondOnRight ? Chest.Type.RIGHT : Chest.Type.LEFT);
            b1.setBlockData(d1, false);
            b2.setBlockData(d2, false);
        }
        var inv = ((org.bukkit.block.Chest) b1.getState()).getInventory();
        Location top = b1.getLocation().add(0.5, 1, 0.5);
        for (ItemStack it : loot)
            for (ItemStack rest : inv.addItem(it).values()) world.dropItemNaturally(top, rest);
        // head of the dead player on top (break it to pick it up: it makes a golden head)
        Block above = b1.getRelative(BlockFace.UP);
        if (above.getType().isAir() || above.isReplaceable()) {
            above.setType(Material.PLAYER_HEAD, false);
            if (above.getState() instanceof Skull sk && head.getItemMeta() instanceof SkullMeta sm) {
                sk.setOwningPlayer(sm.getOwningPlayer());
                sk.update(true, false);
            }
        } else {
            world.dropItemNaturally(top, head);
        }
    }

    private static boolean free(Block b) {
        Block up = b.getRelative(BlockFace.UP);
        Block down = b.getRelative(BlockFace.DOWN);
        return (b.getType().isAir() || (b.isReplaceable() && !b.isLiquid()))
                && (up.getType().isAir() || (up.isReplaceable() && !up.isLiquid()))
                && down.getType().isSolid();
    }

    /** A free spot near the death (going down first if the player died in the air). */
    private static Location findSpot(Location d) {
        World w = d.getWorld();
        Block b = d.getBlock();
        for (int i = 0; i < 40 && b.getY() > w.getMinHeight() + 1 && !b.getRelative(BlockFace.DOWN).getType().isSolid()
                && !b.getRelative(BlockFace.DOWN).isLiquid(); i++) b = b.getRelative(BlockFace.DOWN);
        for (int r = 0; r <= 3; r++)
            for (int dy = 0; dy <= 2; dy++)
                for (int dx = -r; dx <= r; dx++)
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        Block c = b.getRelative(dx, dy, dz);
                        if (free(c)) return c.getLocation();
                        c = b.getRelative(dx, -dy, dz);
                        if (free(c)) return c.getLocation();
                    }
        return null;
    }
}
