package dev.melondev.meloncore.core.command;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe bounded cooldown tracker with explicit quit cleanup to prevent memory leaks.
 */
public class CooldownTracker {

    private final Map<String, Map<UUID, Instant>> expirations = new ConcurrentHashMap<>();

    public Duration remaining(String bucket, UUID playerId) {
        Objects.requireNonNull(bucket, "bucket");
        Objects.requireNonNull(playerId, "playerId");
        Map<UUID, Instant> map = expirations.get(bucket);
        if (map == null) {
            return Duration.ZERO;
        }
        Instant until = map.get(playerId);
        if (until == null) {
            return Duration.ZERO;
        }
        Instant now = Instant.now();
        if (!until.isAfter(now)) {
            map.remove(playerId, until);
            return Duration.ZERO;
        }
        return Duration.between(now, until);
    }

    public boolean isOnCooldown(String bucket, UUID playerId) {
        return !remaining(bucket, playerId).isZero();
    }

    public void put(String bucket, UUID playerId, Duration duration) {
        Objects.requireNonNull(bucket, "bucket");
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(duration, "duration");
        if (duration.isZero() || duration.isNegative()) {
            return;
        }
        expirations.computeIfAbsent(bucket, ignored -> new ConcurrentHashMap<>())
                .put(playerId, Instant.now().plus(duration));
    }

    public void clear(String bucket, UUID playerId) {
        Map<UUID, Instant> map = expirations.get(bucket);
        if (map != null) {
            map.remove(playerId);
        }
    }

    public void clearAllForPlayer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        for (Map<UUID, Instant> map : expirations.values()) {
            map.remove(playerId);
        }
    }

    public void clearAll() {
        expirations.clear();
    }
}
