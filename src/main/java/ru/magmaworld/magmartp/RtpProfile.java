package ru.magmaworld.magmartp;

import org.bukkit.Material;
import java.util.List;

public record RtpProfile(
        String id,
        String worldName,
        int minRadius,
        int maxRadius,
        double cost,
        int cooldownSeconds,
        String permission,
        int slot,
        Material material,
        String displayName,
        List<String> lore
) {
    public boolean isEventProfile() {
        return "events".equalsIgnoreCase(id);
    }
}
