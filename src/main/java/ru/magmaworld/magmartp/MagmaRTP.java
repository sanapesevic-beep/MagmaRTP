package ru.magmaworld.magmartp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MagmaRTP extends JavaPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
            .character('&')
            .hexCharacter('#')
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private Economy economy;
    private FileConfiguration messagesConfig;
    private File messagesFile;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Map<String, RtpProfile> profiles = new LinkedHashMap<>();

    private RtpManager rtpManager;
    private RtpMenu rtpMenu;

    @Override
    public void onEnable() {
        if (!setupEconomy()) {
            getLogger().severe("Vault экономика не найдена! Отключаю плагин.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        saveDefaultConfig();
        loadMessages();
        loadProfiles();

        this.rtpManager = new RtpManager(this);
        this.rtpMenu = new RtpMenu(this);
        syncEventCenterFromConfig();

        RtpCommand rtpCommand = new RtpCommand(this);
        PluginCommand cmd = Objects.requireNonNull(getCommand("rtp"));
        cmd.setExecutor(rtpCommand);
        cmd.setTabCompleter(rtpCommand);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(rtpManager, this);
        getServer().getPluginManager().registerEvents(rtpMenu, this);

        getLogger().info("MagmaRTP успешно запущен! Загружено профилей: " + profiles.size());
    }

    @Override
    public void onDisable() {
        if (rtpManager != null) {
            rtpManager.shutdown();
        }
    }

    public void reloadPlugin() {
        reloadConfig();
        loadMessages();
        loadProfiles();
        syncEventCenterFromConfig();
    }

    public void syncEventCenterFromConfig() {
        if (rtpManager == null) return;
        ConfigurationSection section = getConfig().getConfigurationSection("events.center");
        if (section == null) {
            rtpManager.setEventCenter(null);
            return;
        }

        String worldName = section.getString("world");
        if (worldName == null || worldName.isBlank()) {
            rtpManager.setEventCenter(null);
            return;
        }

        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            rtpManager.setEventCenter(null);
            return;
        }

        double x = section.getDouble("x", 0.0);
        double z = section.getDouble("z", 0.0);
        rtpManager.setEventCenter(new Location(world, x, 64.0, z));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRtpPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        if (!raw.startsWith("/")) return;

        String withoutSlash = raw.substring(1);
        String[] parts = withoutSlash.split("\\s+");
        String cmd = parts[0].toLowerCase(Locale.ROOT);

        if (!cmd.equals("rtp") && !cmd.equals("magmartp:rtp") && !cmd.equals("betternrtp:rtp")) {
            return;
        }

        event.setCancelled(true);
        String[] args = parts.length > 1
                ? Arrays.copyOfRange(parts, 1, parts.length)
                : new String[0];

        PluginCommand pluginCommand = getCommand("rtp");
        if (pluginCommand != null && pluginCommand.getExecutor() != null) {
            pluginCommand.getExecutor().onCommand(event.getPlayer(), pluginCommand, "rtp", args);
        }
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    private void loadMessages() {
        messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
        messagesConfig = YamlConfiguration.loadConfiguration(messagesFile);
    }

    public void loadProfiles() {
        profiles.clear();
        ConfigurationSection section = getConfig().getConfigurationSection("profiles");
        if (section == null) return;

        for (String key : section.getKeys(false)) {
            ConfigurationSection p = section.getConfigurationSection(key);
            if (p == null) continue;

            String worldName = p.getString("world", "world");
            int minRadius = p.getInt("min-radius", 100);
            int maxRadius = p.getInt("max-radius", 800);
            double cost = p.getDouble("cost", "events".equalsIgnoreCase(key) ? 7500.0 : 0.0);
            int cooldown = p.getInt("cooldown", 0);
            String permission = p.getString("permission", "");

            ConfigurationSection itemSec = p.getConfigurationSection("menu-item");
            int slot = itemSec != null ? itemSec.getInt("slot", 13) : 13;
            String matName = itemSec != null ? itemSec.getString("material", "ENDER_PEARL") : "ENDER_PEARL";
            Material material = Material.matchMaterial(matName);
            if (material == null) material = Material.ENDER_PEARL;

            String displayName = itemSec != null ? itemSec.getString("name", key) : key;
            List<String> lore = itemSec != null ? itemSec.getStringList("lore") : List.of();

            profiles.put(key.toLowerCase(Locale.ROOT), new RtpProfile(
                    key.toLowerCase(Locale.ROOT), worldName, minRadius, maxRadius, cost, cooldown,
                    permission, slot, material, displayName, lore
            ));
        }
    }

    public Component format(String raw) {
        if (raw == null) return Component.empty();
        String prefix = messagesConfig != null ? messagesConfig.getString("prefix", "") : "";
        String replaced = raw.replace("%prefix%", prefix);

        if (replaced.contains("<") && replaced.contains(">")) {
            return miniMessage.deserialize("<!italic>" + replaced);
        }

        Matcher matcher = HEX_AMP_PATTERN.matcher(replaced);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(sb, "&#" + matcher.group(1).toUpperCase(Locale.ROOT));
        }
        matcher.appendTail(sb);

        return LEGACY_SERIALIZER.deserialize(sb.toString()).decoration(TextDecoration.ITALIC, false);
    }

    public String getRawMessage(String path) {
        if (messagesConfig == null) return "<red>Missing message: " + path;
        if ("no-event".equals(path) && !messagesConfig.contains("no-event")) {
            return "&#FF4444На текущий момент нет события.";
        }
        return messagesConfig.getString(path, "<red>Missing message: " + path);
    }

    public Component getMessage(String path) {
        return format(getRawMessage(path));
    }

    public Economy getEconomy() {
        return economy;
    }

    public Map<String, RtpProfile> getProfiles() {
        return profiles;
    }

    public RtpManager getRtpManager() {
        return rtpManager;
    }

    public RtpMenu getRtpMenu() {
        return rtpMenu;
    }
}
