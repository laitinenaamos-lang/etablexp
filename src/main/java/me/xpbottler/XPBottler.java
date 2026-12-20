package me.xpbottler;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;

public final class XPBottler extends JavaPlugin implements Listener {

    private int xpPerBottle;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        xpPerBottle = Math.max(1, getConfig().getInt("xp-per-bottle", 7));
        getServer().getPluginManager().registerEvents(this, this);
    }

    // ---------------------------------------------------------------
    //  Exact vanilla XP math
    // ---------------------------------------------------------------

    /** Total XP needed to reach the START of the given level. */
    private static long levelToTotalXp(int level) {
        if (level <= 16) return (long) (level * level + 6L * level);
        if (level <= 31) return Math.round(2.5 * level * level - 40.5 * level + 360);
        return Math.round(4.5 * level * level - 162.5 * level + 2220);
    }

    /** XP needed to go from this level to the next. */
    private static int xpToNextLevel(int level) {
        if (level <= 15) return 2 * level + 7;
        if (level <= 30) return 5 * level - 38;
        return 9 * level - 158;
    }

    /** Player's exact total XP. */
    private static long getTotalXp(Player p) {
        int level = p.getLevel();
        return levelToTotalXp(level) + Math.round(p.getExp() * xpToNextLevel(level));
    }

    /** Sets the player's XP to an exact total. */
    private static void setTotalXp(Player p, long total) {
        p.setExp(0f);
        p.setLevel(0);
        p.setTotalExperience(0);
        if (total > 0) p.giveExp((int) Math.min(total, Integer.MAX_VALUE));
    }

    // ---------------------------------------------------------------
    //  Filling bottles at the enchanting table
    // ---------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onTableClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null
                || event.getClickedBlock().getType() != Material.ENCHANTING_TABLE) return;

        EquipmentSlot hand = event.getHand();
        if (hand == null) return;

        Player player = event.getPlayer();
        ItemStack held = player.getInventory().getItem(hand);
        if (held == null || held.getType() != Material.GLASS_BOTTLE) return;

        // Don't open the enchanting GUI
        event.setCancelled(true);

        long totalXp = getTotalXp(player);
        long affordable = totalXp / xpPerBottle;
        if (affordable <= 0) return;

        int toFill = player.isSneaking() ? held.getAmount() : 1;
        toFill = (int) Math.min(toFill, affordable);

        // Take the empty bottles
        if (held.getAmount() - toFill <= 0) {
            player.getInventory().setItem(hand, null);
        } else {
            held.setAmount(held.getAmount() - toFill);
            player.getInventory().setItem(hand, held);
        }

        // Drain exact XP
        setTotalXp(player, totalXp - (long) toFill * xpPerBottle);

        // Give plain vanilla XP bottles (stacks of up to 64)
        int remaining = toFill;
        while (remaining > 0) {
            int stackSize = Math.min(64, remaining);
            Map<Integer, ItemStack> leftover =
                    player.getInventory().addItem(new ItemStack(Material.EXPERIENCE_BOTTLE, stackSize));
            leftover.values().forEach(i ->
                    player.getWorld().dropItemNaturally(player.getLocation(), i));
            remaining -= stackSize;
        }

        player.playSound(player.getLocation(), Sound.ITEM_BOTTLE_FILL, 1f, 1f);
    }

    // ---------------------------------------------------------------
    //  Throwing: every XP bottle gives the exact fixed amount
    //  (instead of vanilla's random 3-11), so bottled XP is lossless.
    // ---------------------------------------------------------------

    @EventHandler
    public void onBottleBreak(ExpBottleEvent event) {
        event.setExperience(xpPerBottle);
    }
}
