package dev.melondev.meloncore.api.model;

import java.util.Objects;

public record AchievementRecord(
        String id,
        String title,
        String description,
        String metric,
        long threshold,
        String iconMaterial
) {
    public AchievementRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(iconMaterial, "iconMaterial");
    }
}
