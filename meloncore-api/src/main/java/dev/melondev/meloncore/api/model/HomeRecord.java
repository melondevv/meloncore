package dev.melondev.meloncore.api.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record HomeRecord(
        UUID owner,
        String name,
        String worldName,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        Instant createdAt
) {
    public HomeRecord {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(worldName, "worldName");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
