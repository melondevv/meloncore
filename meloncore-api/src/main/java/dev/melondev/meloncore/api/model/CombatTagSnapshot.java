package dev.melondev.meloncore.api.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CombatTagSnapshot(
        UUID playerId,
        UUID opponentId,
        Instant expiresAt,
        String reason
) {
    public CombatTagSnapshot {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(reason, "reason");
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public long remainingSeconds(Instant now) {
        long ms = expiresAt.toEpochMilli() - now.toEpochMilli();
        return ms <= 0 ? 0 : (ms + 999) / 1000;
    }
}
