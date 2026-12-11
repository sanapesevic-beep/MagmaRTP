package ru.magmaworld.magmartp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class MagmaRTP extends JavaPlugin {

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

        RtpCommand rtpCommand = new RtpCommand(this);
        Objects.requireNonNull(getCommand("rtp")).setExecutor(rtpCommand);
        Objects.requireNonNull(getCommand("rtp")).setTabCompleter(rtpCommand);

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
            double cost = p.getDouble("cost", 0.0);
            int cooldown = p.getInt("cooldown", 0);
            String permission = p.getString("permission", "");

            ConfigurationSection itemSec = p.getConfigurationSection("menu-item");
            int slot = itemSec != null ? itemSec.getInt("slot", 13) : 13;
            String matName = itemSec != null ? itemSec.getString("material", "ENDER_PEARL") : "ENDER_PEARL";
            Material material = Material.matchMaterial(matName);
            if (material == null) material = Material.ENDER_PEARL;

            String displayName = itemSec != null ? itemSec.getString("name", key) : key;
            List<String> lore = itemSec != null ? itemSec.getStringList("lore") : List.of();

            profiles.put(key.toLowerCase(), new RtpProfile(
                    key.toLowerCase(), worldName, minRadius, maxRadius, cost, cooldown,
                    permission, slot, material, displayName, lore
            ));
        }
    }

    public Component format(String raw) {
        String prefix = messagesConfig.getString("prefix", "");
        String replaced = raw.replace("%prefix%", prefix);
        return miniMessage.deserialize("<!italic>" + replaced);
    }

    public String getRawMessage(String path) {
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
