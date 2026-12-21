package ru.magmaworld.magmartp;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class RtpManager implements Listener {

    private static final double DEFAULT_EVENTS_COST = 7500.0;
    private static final int DEFAULT_EVENT_MIN_RADIUS = 100;
    private static final int DEFAULT_EVENT_MAX_RADIUS = 300;

    private final MagmaRTP plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> pendingTeleports = new ConcurrentHashMap<>();
    private final Map<UUID, Location> startLocations = new ConcurrentHashMap<>();
    private volatile Location runtimeEventCenter;

    public RtpManager(MagmaRTP plugin) {
        this.plugin = plugin;
    }

    public void setEventCenter(Location center) {
        this.runtimeEventCenter = center == null ? null : center.clone();
    }

    public boolean hasActiveEvent() {
        if (!plugin.getConfig().getBoolean("events.enabled", false)) {
            return false;
        }
        Location center = getEventCenter();
        return center != null && center.getWorld() != null;
    }

    public Location getEventCenter() {
        if (runtimeEventCenter != null && runtimeEventCenter.getWorld() != null) {
            return runtimeEventCenter.clone();
        }

        ConfigurationSection section = plugin.getConfig().getConfigurationSection("events.center");
        if (section == null) {
            return null;
        }

        String worldName = section.getString("world");
        if (worldName == null || worldName.isBlank()) {
            return null;
        }

        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }

        double x = section.getDouble("x", 0.0);
        double z = section.getDouble("z", 0.0);
        return new Location(world, x, 64.0, z);
    }

    private boolean isEventRtp(RtpProfile profile) {
        return "events".equalsIgnoreCase(profile.id());
    }

    private double getEffectiveCost(RtpProfile profile) {
        if (isEventRtp(profile) && profile.cost() <= 0) {
            return DEFAULT_EVENTS_COST;
        }
        return profile.cost();
    }

    public long getRemainingCooldown(Player player, RtpProfile profile) {
        if (profile.cooldownSeconds() <= 0 || player.hasPermission("magmartp.bypass.cooldown")) {
            return 0;
        }
        Map<String, Long> playerCooldowns = cooldowns.get(player.getUniqueId());
        if (playerCooldowns == null) return 0;

        Long expireTime = playerCooldowns.get(profile.id());
        if (expireTime == null) return 0;

        long remaining = (expireTime - System.currentTimeMillis()) / 1000L;
        return Math.max(0, remaining);
    }

    private void setCooldown(Player player, RtpProfile profile) {
        if (profile.cooldownSeconds() <= 0 || player.hasPermission("magmartp.bypass.cooldown")) return;
        cooldowns.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>())
                .put(profile.id(), System.currentTimeMillis() + (profile.cooldownSeconds() * 1000L));
    }

    public void startTeleport(Player player, RtpProfile profile) {
        UUID uuid = player.getUniqueId();

        if (pendingTeleports.containsKey(uuid)) {
            player.sendMessage(plugin.getMessage("already-teleporting"));
            return;
        }

        if (profile.permission() != null && !profile.permission().isEmpty() && !player.hasPermission(profile.permission())) {
            player.sendMessage(plugin.getMessage("no-permission"));
            return;
        }

        long cdLeft = getRemainingCooldown(player, profile);
        if (cdLeft > 0) {
            player.sendMessage(plugin.format(plugin.getRawMessage("cooldown")
                    .replace("%time%", String.valueOf(cdLeft))));
            return;
        }

        double cost = getEffectiveCost(profile);
        if (cost > 0 && !player.hasPermission("magmartp.bypass.cost")) {
            if (!plugin.getEconomy().has(player, cost)) {
                player.sendMessage(plugin.format(plugin.getRawMessage("no-money")
                        .replace("%cost%", formatCost(cost))));
                return;
            }
        }

        Location center = null;
        World world;
        if (isEventRtp(profile)) {
            if (!hasActiveEvent()) {
                player.sendMessage(plugin.format("&#FF4444На текущий момент нет события."));
                return;
            }
            center = getEventCenter();
            world = center.getWorld();
        } else {
            world = Bukkit.getWorld(profile.worldName());
            if (world == null) {
                player.sendMessage(plugin.getMessage("world-not-found"));
                return;
            }
        }

        final Location targetCenter = center;
        int delay = player.hasPermission("magmartp.bypass.delay") ? 0 : plugin.getConfig().getInt("teleport-delay", 3);

        if (delay <= 0) {
            executeSearchAndTeleport(player, world, targetCenter, profile);
            return;
        }

        startLocations.put(uuid, player.getLocation().clone());
        player.sendMessage(plugin.format(plugin.getRawMessage("teleport-start")
                .replace("%time%", String.valueOf(delay))));

        BukkitTask task = new BukkitRunnable() {
            int secondsLeft = delay;

            @Override
            public void run() {
                if (!player.isOnline()) {
                    cancelTeleport(uuid, false);
                    return;
                }

                if (secondsLeft <= 0) {
                    pendingTeleports.remove(uuid);
                    startLocations.remove(uuid);
                    cancel();
                    executeSearchAndTeleport(player, world, targetCenter, profile);
                    return;
                }

                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.0f);
                secondsLeft--;
            }
        }.runTaskTimer(plugin, 0L, 20L);

        pendingTeleports.put(uuid, task);
    }

    private void executeSearchAndTeleport(Player player, World world, Location eventCenter, RtpProfile profile) {
        player.sendMessage(plugin.getMessage("searching"));
        double cost = getEffectiveCost(profile);

        findSafeLocation(world, eventCenter, profile, 20).thenAccept(location -> {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;

                if (location == null) {
                    player.sendMessage(plugin.getMessage("no-safe-location"));
                    return;
                }

                if (cost > 0 && !player.hasPermission("magmartp.bypass.cost")) {
                    if (!plugin.getEconomy().has(player, cost)) {
                        player.sendMessage(plugin.format(plugin.getRawMessage("no-money")
                                .replace("%cost%", formatCost(cost))));
                        return;
                    }
                    plugin.getEconomy().withdrawPlayer(player, cost);
                }

                setCooldown(player, profile);
                player.teleportAsync(location).thenRun(() -> {
                    player.playSound(location, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
                    player.sendMessage(plugin.format(plugin.getRawMessage("teleport-success")
                            .replace("%x%", String.valueOf(location.getBlockX()))
                            .replace("%y%", String.valueOf(location.getBlockY()))
                            .replace("%z%", String.valueOf(location.getBlockZ()))
                            .replace("%world%", world.getName())));
                });
            });
        });
    }

    private CompletableFuture<Location> findSafeLocation(World world, Location eventCenter, RtpProfile profile, int attemptsLeft) {
        if (attemptsLeft <= 0) {
            return CompletableFuture.completedFuture(null);
        }

        int min;
        int max;
        int centerX = 0;
        int centerZ = 0;

        if (isEventRtp(profile) && eventCenter != null) {
            min = plugin.getConfig().getInt("events.min-radius", DEFAULT_EVENT_MIN_RADIUS);
            max = plugin.getConfig().getInt("events.max-radius", DEFAULT_EVENT_MAX_RADIUS);
            centerX = eventCenter.getBlockX();
            centerZ = eventCenter.getBlockZ();
        } else {
            min = profile.minRadius();
            max = profile.maxRadius();
        }

        int clampedMin = Math.min(min, max);
        int clampedMax = Math.max(min, max);

        double angle = ThreadLocalRandom.current().nextDouble(0, Math.PI * 2);
        double distance = ThreadLocalRandom.current().nextDouble(clampedMin, clampedMax + 1);

        int x = centerX + (int) Math.round(Math.cos(angle) * distance);
        int z = centerZ + (int) Math.round(Math.sin(angle) * distance);

        return world.getChunkAtAsync(x >> 4, z >> 4).thenCompose(chunk -> {
            Location safe = getSafeLocationInColumn(world, x, z);
            if (safe != null) {
                return CompletableFuture.completedFuture(safe);
            }
            return findSafeLocation(world, eventCenter, profile, attemptsLeft - 1);
        });
    }

    private Location getSafeLocationInColumn(World world, int x, int z) {
        if (world.getEnvironment() == World.Environment.NETHER) {
            for (int y = 32; y < 120; y++) {
                Block floor = world.getBlockAt(x, y, z);
                Block body = world.getBlockAt(x, y + 1, z);
                Block head = world.getBlockAt(x, y + 2, z);
                if (isSafeFloor(floor) && isPassable(body) && isPassable(head)) {
                    return new Location(world, x + 0.5, y + 1, z + 0.5);
                }
            }
            return null;
        }

        int y = world.getHighestBlockYAt(x, z);
        if (y <= world.getMinHeight()) return null;

        Block floor = world.getBlockAt(x, y, z);
        Block body = world.getBlockAt(x, y + 1, z);
        Block head = world.getBlockAt(x, y + 2, z);

        if (isSafeFloor(floor) && isPassable(body) && isPassable(head)) {
            return new Location(world, x + 0.5, y + 1, z + 0.5);
        }
        return null;
    }

    private boolean isSafeFloor(Block block) {
        Material type = block.getType();
        if (!type.isSolid()) return false;
        return switch (type) {
            case LAVA, WATER, MAGMA_BLOCK, CACTUS, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE,
                 SWEET_BERRY_BUSH, POWDER_SNOW, BEDROCK, VOID_AIR, CAVE_AIR, AIR -> false;
            default -> true;
        };
    }

    private boolean isPassable(Block block) {
        return block.isEmpty() || (!block.isLiquid() && !block.getType().isSolid());
    }

    private String formatCost(double cost) {
        if (cost == Math.rint(cost)) {
            return String.valueOf((long) cost);
        }
        return String.valueOf(cost);
    }

    public void cancelTeleport(UUID uuid, boolean notify) {
        BukkitTask task = pendingTeleports.remove(uuid);
        startLocations.remove(uuid);
        if (task != null) {
            task.cancel();
            if (notify) {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null && player.isOnline()) {
                    player.sendMessage(plugin.getMessage("teleport-cancelled"));
                }
            }
        }
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (!pendingTeleports.containsKey(uuid)) return;

        Location start = startLocations.get(uuid);
        Location to = event.getTo();
        if (start == null || to == null) return;

        if (start.getBlockX() != to.getBlockX() || start.getBlockY() != to.getBlockY() || start.getBlockZ() != to.getBlockZ()) {
            cancelTeleport(uuid, true);
        }
    }

    @EventHandler
    public void onPlayerDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (pendingTeleports.containsKey(player.getUniqueId())) {
                cancelTeleport(player.getUniqueId(), true);
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        cancelTeleport(event.getPlayer().getUniqueId(), false);
    }

    public void shutdown() {
        for (BukkitTask task : pendingTeleports.values()) {
            task.cancel();
        }
        pendingTeleports.clear();
        startLocations.clear();
        cooldowns.clear();
    }
}
