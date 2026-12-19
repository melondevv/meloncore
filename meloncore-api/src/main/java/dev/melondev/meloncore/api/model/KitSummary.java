package dev.melondev.meloncore.api.model;

import java.time.Duration;
import java.util.Objects;

public record KitSummary(
        String id,
        String displayName,
        String iconMaterial,
        Duration cooldown,
        boolean permissionRequired,
        int itemCount
) {
    public KitSummary {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(iconMaterial, "iconMaterial");
        Objects.requireNonNull(cooldown, "cooldown");
    }
}
