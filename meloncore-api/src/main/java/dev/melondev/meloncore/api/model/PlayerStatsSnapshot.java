package dev.melondev.meloncore.api.model;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record PlayerStatsSnapshot(
        UUID playerId,
        String lastKnownName,
        long kills,
        long deaths,
        long currentKillStreak,
        long bestKillStreak,
        long mobKills,
        long blocksBroken,
        long blocksPlaced,
        long playtimeSeconds,
        Set<String> unlockedAchievements
) {
    public PlayerStatsSnapshot {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(lastKnownName, "lastKnownName");
        unlockedAchievements = unlockedAchievements == null ? Set.of() : Set.copyOf(unlockedAchievements);
    }

    public double kdr() {
        return deaths <= 0 ? kills : (double) kills / (double) deaths;
    }
}
