package ru.magmaworld.magmartp;

import net.kyori.adventure.text.Component;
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

public class RtpMenu implements Listener {

    private final MagmaRTP plugin;

    public RtpMenu(MagmaRTP plugin) {
        this.plugin = plugin;
    }

    public void open(Player player) {
        int size = plugin.getConfig().getInt("menu.size", 27);
        Component title = plugin.format(plugin.getConfig().getString("menu.title", "Телепортация"));

        RtpHolder holder = new RtpHolder();
        Inventory inv = Bukkit.createInventory(holder, size, title);
        holder.setInventory(inv);

        if (plugin.getConfig().getBoolean("menu.filler.enabled", true)) {
            Material fillerMat = Material.matchMaterial(plugin.getConfig().getString("menu.filler.material", "BLACK_STAINED_GLASS_PANE"));
            if (fillerMat == null) fillerMat = Material.BLACK_STAINED_GLASS_PANE;
            ItemStack filler = new ItemStack(fillerMat);
            ItemMeta meta = filler.getItemMeta();
            if (meta != null) {
                meta.displayName(plugin.format(plugin.getConfig().getString("menu.filler.name", " ")));
                filler.setItemMeta(meta);
            }
            for (int i = 0; i < size; i++) {
                inv.setItem(i, filler);
            }
        }

        for (RtpProfile profile : plugin.getProfiles().values()) {
            if (profile.slot() < 0 || profile.slot() >= size) continue;
            inv.setItem(profile.slot(), buildProfileItem(player, profile));
        }

        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
        player.openInventory(inv);
    }

    private ItemStack buildProfileItem(Player player, RtpProfile profile) {
        ItemStack item = new ItemStack(profile.material());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        meta.displayName(plugin.format(profile.displayName()));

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
            loreComponents.add(plugin.format(line.replace("%status%", status)));
        }
        meta.lore(loreComponents);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof RtpHolder)) return;
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) return;
        int clickedSlot = event.getRawSlot();

        for (RtpProfile profile : plugin.getProfiles().values()) {
            if (profile.slot() == clickedSlot) {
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
