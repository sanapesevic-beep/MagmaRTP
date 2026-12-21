package ru.magmaworld.magmartp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class RtpMenu implements Listener {

    private static final int MENU_SIZE = 54;
    private static final int BACK_SLOT = 49;

    // Аккуратная рамка только по краям (центр свободен)
    private static final Set<Integer> ORANGE_BORDER_SLOTS = Set.of(
            0, 8, 9, 17, 36, 44, 45, 53
    );
    private static final Set<Integer> BLACK_BORDER_SLOTS = Set.of(
            1, 2, 6, 7, 18, 27, 35, 46, 47, 51, 52
    );

    private final MagmaRTP plugin;

    public RtpMenu(MagmaRTP plugin) {
        this.plugin = plugin;
    }

    public void open(Player player) {
        String rawTitle = plugin.getConfig().getString("menu.title", "&#FF8800&lРТП &8| &#FF5500MagmaWorld");
        Component title = noItalic(plugin.format(rawTitle));

        RtpHolder holder = new RtpHolder();
        Inventory inv = Bukkit.createInventory(holder, MENU_SIZE, title);
        holder.setInventory(inv);

        applySideBorder(inv);

        for (RtpProfile profile : plugin.getProfiles().values()) {
            if ("events".equalsIgnoreCase(profile.id())) continue;
            int slot = resolveProfileSlot(profile);
            if (slot < 0 || slot >= MENU_SIZE) continue;
            inv.setItem(slot, buildProfileItem(player, profile));
        }

        inv.setItem(BACK_SLOT, buildBackButton());

        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
        player.openInventory(inv);
    }

    private int resolveProfileSlot(RtpProfile profile) {
        int rawSlot = profile.slot();
        // Спускаем старые слоты 2-го ряда (11/13/15) на строку ниже (20/22/24)
        if (rawSlot >= 9 && rawSlot <= 17) {
            return rawSlot + 9;
        }
        return rawSlot;
    }

    private void applySideBorder(Inventory inv) {
        ItemStack orangeGlass = createGlass(Material.ORANGE_STAINED_GLASS_PANE, " ");
        ItemStack blackGlass = createGlass(Material.BLACK_STAINED_GLASS_PANE, " ");

        for (int slot : ORANGE_BORDER_SLOTS) {
            inv.setItem(slot, orangeGlass);
        }
        for (int slot : BLACK_BORDER_SLOTS) {
            inv.setItem(slot, blackGlass);
        }
    }

    private ItemStack createGlass(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(noItalic(plugin.format(name)));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildBackButton() {
        ItemStack item = new ItemStack(Material.SPECTRAL_ARROW);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(noItalic(plugin.format("&#FF3F50&l← Назад в меню")));
            List<Component> lore = List.of(
                    Component.empty(),
                    noItalic(plugin.format(" &fНажмите &#FF3F50сюда&f, чтобы")),
                    noItalic(plugin.format(" &fвернуться в главное меню")),
                    Component.empty()
            );
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildProfileItem(Player player, RtpProfile profile) {
        ItemStack item = new ItemStack(profile.material());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        meta.displayName(noItalic(plugin.format(profile.displayName())));

        String status;
        long cdLeft = plugin.getRtpManager().getRemainingCooldown(player, profile);

        if (profile.permission() != null && !profile.permission().isEmpty() && !player.hasPermission(profile.permission())) {
            status = plugin.getRawMessage("menu-status.no-perm");
        } else if (cdLeft > 0) {
            status = plugin.getRawMessage("menu-status.cooldown").replace("%time%", String.valueOf(cdLeft));
        } else if (profile.cost() > 0 && !plugin.getEconomy().has(player, profile.cost())) {
            status = plugin.getRawMessage("menu-status.no-money");
        } else {
            status = plugin.getRawMessage("menu-status.ready");
        }

        List<Component> loreComponents = new ArrayList<>();
        for (String line : profile.lore()) {
            String formatted = line
                    .replace("%status%", status)
                    .replace("%cost%", formatCost(profile.cost()));
            loreComponents.add(noItalic(plugin.format(formatted)));
        }
        meta.lore(loreComponents);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    private String formatCost(double cost) {
        if (cost <= 0) return "Бесплатно";
        if (cost == Math.rint(cost)) {
            return (long) cost + " монет";
        }
        return cost + " монет";
    }

    private Component noItalic(Component component) {
        return component.decoration(TextDecoration.ITALIC, false);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof RtpHolder)) return;
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) return;
        int clickedSlot = event.getRawSlot();

        if (clickedSlot == BACK_SLOT) {
            player.closeInventory();
            player.performCommand("menu");
            return;
        }

        for (RtpProfile profile : plugin.getProfiles().values()) {
            if ("events".equalsIgnoreCase(profile.id())) continue;
            if (resolveProfileSlot(profile) == clickedSlot) {
                player.closeInventory();
                plugin.getRtpManager().startTeleport(player, profile);
                return;
            }
        }
    }

    public static class RtpHolder implements InventoryHolder {
        private Inventory inventory;

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }
}
