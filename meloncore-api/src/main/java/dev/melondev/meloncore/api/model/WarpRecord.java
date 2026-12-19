package dev.melondev.meloncore.api.model;

import java.time.Instant;
import java.util.Objects;

public record WarpRecord(
        String name,
        String worldName,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        String permission,
        String iconMaterial,
        Instant createdAt
) {
    public WarpRecord {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(worldName, "worldName");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
