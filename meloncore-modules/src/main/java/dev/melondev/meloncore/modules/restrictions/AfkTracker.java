package dev.melondev.meloncore.modules.restrictions;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Thread-safe AFK activity tracker keyed by player UUID with explicit per-player cleanup.
 */
public final class AfkTracker {

    private final LongSupplier clock;
    private final ConcurrentHashMap<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    private final Set<UUID> afkPlayers = ConcurrentHashMap.newKeySet();

    public AfkTracker(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public long now() {
        return clock.getAsLong();
    }

    public void recordActivity(UUID playerId) {
        if (playerId == null) {
            return;
        }
        lastActivity.put(playerId, now());
    }

    /**
     * Records activity and clears AFK state.
     *
     * @return true if the player was previously marked AFK.
     */
    public boolean recordActivityAndClear(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        lastActivity.put(playerId, now());
        return afkPlayers.remove(playerId);
    }

    public boolean markAfk(UUID playerId) {
        return playerId != null && afkPlayers.add(playerId);
    }

    public boolean clearAfk(UUID playerId) {
        return playerId != null && afkPlayers.remove(playerId);
    }

    public boolean isAfk(UUID playerId) {
        return playerId != null && afkPlayers.contains(playerId);
    }

    public boolean isExpired(UUID playerId, long timeoutMillis) {
        if (playerId == null || timeoutMillis <= 0) {
            return false;
        }
        Long last = lastActivity.get(playerId);
        if (last == null) {
            return false;
        }
        return now() - last >= timeoutMillis;
    }

    public void clearPlayer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        lastActivity.remove(playerId);
        afkPlayers.remove(playerId);
    }

    public void clearAll() {
        lastActivity.clear();
        afkPlayers.clear();
    }

    public boolean isTracked(UUID playerId) {
        return playerId != null && lastActivity.containsKey(playerId);
    }

    public int trackedCount() {
        return lastActivity.size();
    }

    public int afkCount() {
        return afkPlayers.size();
    }
}
