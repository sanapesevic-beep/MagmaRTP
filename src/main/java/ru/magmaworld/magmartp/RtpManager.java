package ru.magmaworld.magmartp;

import org.bukkit.*;
import org.bukkit.block.Block;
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

    private final MagmaRTP plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> pendingTeleports = new ConcurrentHashMap<>();
    private final Map<UUID, Location> startLocations = new ConcurrentHashMap<>();

    public RtpManager(MagmaRTP plugin) {
        this.plugin = plugin;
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

        if (profile.cost() > 0 && !player.hasPermission("magmartp.bypass.cost")) {
            if (!plugin.getEconomy().has(player, profile.cost())) {
                player.sendMessage(plugin.format(plugin.getRawMessage("no-money")
                        .replace("%cost%", String.valueOf(profile.cost()))));
                return;
            }
        }

        World world = Bukkit.getWorld(profile.worldName());
        if (world == null) {
            player.sendMessage(plugin.getMessage("world-not-found"));
            return;
        }

        int delay = player.hasPermission("magmartp.bypass.delay") ? 0 : plugin.getConfig().getInt("teleport-delay", 3);

        if (delay <= 0) {
            executeSearchAndTeleport(player, world, profile);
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
                    executeSearchAndTeleport(player, world, profile);
                    return;
                }

                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.0f);
                secondsLeft--;
            }
        }.runTaskTimer(plugin, 0L, 20L);

        pendingTeleports.put(uuid, task);
    }
      private void executeSearchAndTeleport(Player player, World world, RtpProfile profile) {
        player.sendMessage(plugin.getMessage("searching"));
        findSafeLocation(world, profile, 15).thenAccept(location -> {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;

                if (location == null) {
                    player.sendMessage(plugin.getMessage("no-safe-location"));
                    return;
                }

                if (profile.cost() > 0 && !player.hasPermission("magmartp.bypass.cost")) {
                    if (!plugin.getEconomy().has(player, profile.cost())) {
                        player.sendMessage(plugin.format(plugin.getRawMessage("no-money")
                                .replace("%cost%", String.valueOf(profile.cost()))));
                        return;
                    }
                    plugin.getEconomy().withdrawPlayer(player, profile.cost());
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

    private CompletableFuture<Location> findSafeLocation(World world, RtpProfile profile, int attemptsLeft) {
        if (attemptsLeft <= 0) {
            return CompletableFuture.completedFuture(null);
        }

        int min = Math.min(profile.minRadius(), profile.maxRadius());
        int max = Math.max(profile.minRadius(), profile.maxRadius());

        double angle = ThreadLocalRandom.current().nextDouble(0, Math.PI * 2);
        double distance = ThreadLocalRandom.current().nextDouble(min, max + 1);

        int x = (int) Math.round(Math.cos(angle) * distance);
        int z = (int) Math.round(Math.sin(angle) * distance);

        return world.getChunkAtAsync(x >> 4, z >> 4).thenCompose(chunk -> {
            Location safe = getSafeLocationInColumn(world, x, z);
            if (safe != null) {
                return CompletableFuture.completedFuture(safe);
            }
            return findSafeLocation(world, profile, attemptsLeft - 1);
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

