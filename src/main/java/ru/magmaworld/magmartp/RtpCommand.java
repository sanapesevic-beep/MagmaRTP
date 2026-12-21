package ru.magmaworld.magmartp;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RtpCommand implements CommandExecutor, TabCompleter {

    private final MagmaRTP plugin;

    public RtpCommand(MagmaRTP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("magmartp.admin")) {
                sender.sendMessage(plugin.getMessage("no-permission"));
                return true;
            }
            plugin.reloadPlugin();
            sender.sendMessage(plugin.getMessage("reload-success"));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.getMessage("only-players"));
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("setevent")) {
            if (!sender.hasPermission("magmartp.admin")) {
                player.sendMessage(plugin.getMessage("no-permission"));
                return true;
            }
            Location loc = player.getLocation();
            plugin.getRtpManager().setEventCenter(loc);
            plugin.getConfig().set("events.enabled", true);
            plugin.getConfig().set("events.center.world", loc.getWorld().getName());
            plugin.getConfig().set("events.center.x", loc.getBlockX());
            plugin.getConfig().set("events.center.z", loc.getBlockZ());
            plugin.saveConfig();
            player.sendMessage(plugin.format("&#FF8800[MagmaRTP] &fТочка ивента сохранена: &#55FF55"
                    + loc.getWorld().getName() + " " + loc.getBlockX() + ", " + loc.getBlockZ()));
            return true;
        }

        if (!player.hasPermission("magmartp.use")) {
            player.sendMessage(plugin.getMessage("no-permission"));
            return true;
        }

        if (args.length == 0) {
            plugin.getRtpMenu().open(player);
            return true;
        }

        String arg = args[0].toLowerCase(Locale.ROOT);
        RtpProfile profile = plugin.getProfiles().get(arg);
        if (profile == null) {
            player.sendMessage(plugin.getMessage("unknown-world"));
            return true;
        }

        plugin.getRtpManager().startTeleport(player, profile);
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) return List.of();

        String prefix = args[0].toLowerCase(Locale.ROOT);
        List<String> suggestions = new ArrayList<>(plugin.getProfiles().keySet());
        if (!suggestions.contains("events")) {
            suggestions.add("events");
        }

        if (sender.hasPermission("magmartp.admin")) {
            suggestions.add("reload");
            suggestions.add("setevent");
        }

        return suggestions.stream()
                .filter(s -> s.startsWith(prefix))
                .distinct()
                .toList();
    }
}
