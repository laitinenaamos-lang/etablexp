package me.xpbottler;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownExpBottle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;

public final class XPBottler extends JavaPlugin implements Listener {

    private NamespacedKey xpKey;
    private int xpPerBottle;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        xpKey = new NamespacedKey(this, "bottle_xp");
        xpPerBottle = Math.max(1, getConfig().getInt("xp-per-bottle", 10));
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

        if (affordable <= 0) {
            player.sendMessage(msg("messages.not-enough-xp", Map.of("%xp%", String.valueOf(xpPerBottle))));
            return;
        }

        int toFill = player.isSneaking() ? held.getAmount() : 1;
        toFill = (int) Math.min(toFill, affordable);

        // Take the bottles
        if (held.getAmount() - toFill <= 0) {
            player.getInventory().setItem(hand, null);
        } else {
            held.setAmount(held.getAmount() - toFill);
            player.getInventory().setItem(hand, held);
        }

        // Drain exact XP
        long drained = (long) toFill * xpPerBottle;
        setTotalXp(player, totalXp - drained);

        // Give XP bottles (stacks of up to 64)
        int remaining = toFill;
        while (remaining > 0) {
            int stackSize = Math.min(64, remaining);
            ItemStack bottle = createXpBottle(stackSize);
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(bottle);
            leftover.values().forEach(i ->
                    player.getWorld().dropItemNaturally(player.getLocation(), i));
            remaining -= stackSize;
        }

        player.playSound(player.getLocation(), Sound.ITEM_BOTTLE_FILL, 1f, 1f);
        player.sendMessage(msg("messages.filled", Map.of(
                "%count%", String.valueOf(toFill),
                "%xp%", String.valueOf(drained))));
    }

    private ItemStack createXpBottle(int amount) {
        ItemStack item = new ItemStack(Material.EXPERIENCE_BOTTLE, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Bottled Experience", NamedTextColor.GREEN)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Contains " + xpPerBottle + " XP", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(xpKey, PersistentDataType.INTEGER, xpPerBottle);
        item.setItemMeta(meta);
        return item;
    }

    // ---------------------------------------------------------------
    //  Throwing: give the exact stored XP instead of random 3-11
    // ---------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof ThrownExpBottle bottle)) return;

        ItemStack item = bottle.getItem();
        if (item == null || !item.hasItemMeta()) return;

        Integer xp = item.getItemMeta().getPersistentDataContainer()
                .get(xpKey, PersistentDataType.INTEGER);
        if (xp == null) return;

        bottle.getPersistentDataContainer().set(xpKey, PersistentDataType.INTEGER, xp);
    }

    @EventHandler
    public void onBottleBreak(ExpBottleEvent event) {
        PersistentDataContainer pdc = event.getEntity().getPersistentDataContainer();
        Integer xp = pdc.get(xpKey, PersistentDataType.INTEGER);
        if (xp == null) return; // vanilla bottle, leave random behavior alone
        event.setExperience(xp);
    }

    // ---------------------------------------------------------------

    private Component msg(String path, Map<String, String> placeholders) {
        String s = getConfig().getString(path, "");
        for (Map.Entry<String, String> e : placeholders.entrySet()) {
            s = s.replace(e.getKey(), e.getValue());
        }
        return LegacyComponentSerializer.legacyAmpersand().deserialize(s);
    }
}
