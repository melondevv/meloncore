package dev.melondev.meloncore.modules.customcontent;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Per-player golden head consumption cooldowns with deterministic clock injection for tests
 * and explicit cleanup on quit/disable to prevent memory leaks.
 */
public final class GoldenHeadCooldowns {

    private final Map<UUID, Long> expiresAtMillis = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public GoldenHeadCooldowns() {
        this(System::currentTimeMillis);
    }

    public GoldenHeadCooldowns(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public long remainingMillis(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        Long until = expiresAtMillis.get(playerId);
        if (until == null) {
            return 0L;
        }
        long now = clock.getAsLong();
        if (until <= now) {
            expiresAtMillis.remove(playerId, until);
            return 0L;
        }
        return until - now;
    }

    public boolean isOnCooldown(UUID playerId) {
        return remainingMillis(playerId) > 0L;
    }

    public void mark(UUID playerId, long durationMillis) {
        Objects.requireNonNull(playerId, "playerId");
        if (durationMillis <= 0L) {
            return;
        }
        expiresAtMillis.put(playerId, clock.getAsLong() + durationMillis);
    }

    public void clear(UUID playerId) {
        if (playerId != null) {
            expiresAtMillis.remove(playerId);
        }
    }

    public void clearAll() {
        expiresAtMillis.clear();
    }

    public int trackedPlayers() {
        return expiresAtMillis.size();
    }
}
