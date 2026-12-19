package dev.melondev.meloncore.api.model;

import java.util.Objects;
import java.util.UUID;

public record LeaderboardEntry(
        int rank,
        UUID playerId,
        String playerName,
        String metric,
        double value
) {
    public LeaderboardEntry {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(playerName, "playerName");
        Objects.requireNonNull(metric, "metric");
    }
}
