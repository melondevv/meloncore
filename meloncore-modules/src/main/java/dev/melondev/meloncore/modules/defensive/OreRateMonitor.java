package dev.melondev.meloncore.modules.defensive;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Advisory sliding-window monitor for suspicious tracked-ore mining rates.
 * It only raises staff alerts; it never auto-bans, kicks, or cancels mining.
 */
public final class OreRateMonitor {

    public record OreRateAlert(UUID playerId, String material, int countInWindow, long windowMs) {}

    private static final class PlayerOreState {
        final Deque<Long> timestamps = new ArrayDeque<>();
        long lastAlertAtMs = Long.MIN_VALUE;
    }

    private final Map<UUID, PlayerOreState> states = new ConcurrentHashMap<>();
    private volatile long windowMs = 60_000L;
    private volatile int threshold = 6;
    private volatile long alertCooldownMs = 30_000L;
    private volatile Set<String> trackedMaterials = DefensiveSettings.DEFAULT_TRACKED_ORES;

    public OreRateMonitor() {}

    public void configure(long windowMs, int threshold, long alertCooldownMs, Set<String> trackedMaterials) {
        this.windowMs = Math.max(1000L, windowMs);
        this.threshold = Math.max(1, threshold);
        this.alertCooldownMs = Math.max(0L, alertCooldownMs);
        if (trackedMaterials != null && !trackedMaterials.isEmpty()) {
            this.trackedMaterials = Set.copyOf(trackedMaterials);
        }
    }

    public boolean isTracked(String materialName) {
        return materialName != null && trackedMaterials.contains(materialName);
    }

    public Optional<OreRateAlert> recordMined(UUID playerId, String materialName, long nowMs) {
        if (playerId == null || materialName == null) {
            return Optional.empty();
        }
        String normalized = materialName.toLowerCase(java.util.Locale.ROOT);
        if (!trackedMaterials.contains(normalized)) {
            return Optional.empty();
        }
        PlayerOreState state = states.computeIfAbsent(playerId, id -> new PlayerOreState());
        synchronized (state) {
            purgeExpired(state, nowMs);
            state.timestamps.addLast(nowMs);
            int count = state.timestamps.size();
            if (count < threshold) {
                return Optional.empty();
            }
            if (state.lastAlertAtMs != Long.MIN_VALUE && nowMs - state.lastAlertAtMs < alertCooldownMs) {
                return Optional.empty();
            }
            state.lastAlertAtMs = nowMs;
            return Optional.of(new OreRateAlert(playerId, normalized, count, windowMs));
        }
    }

    public int countInWindow(UUID playerId, long nowMs) {
        if (playerId == null) {
            return 0;
        }
        PlayerOreState state = states.get(playerId);
        if (state == null) {
            return 0;
        }
        synchronized (state) {
            purgeExpired(state, nowMs);
            return state.timestamps.size();
        }
    }

    private void purgeExpired(PlayerOreState state, long nowMs) {
        long cutoff = nowMs - windowMs;
        while (!state.timestamps.isEmpty() && state.timestamps.peekFirst() <= cutoff) {
            state.timestamps.removeFirst();
        }
    }

    public void prune(long nowMs) {
        states.entrySet().removeIf(entry -> {
            PlayerOreState state = entry.getValue();
            synchronized (state) {
                purgeExpired(state, nowMs);
                return state.timestamps.isEmpty();
            }
        });
    }

    public void clear(UUID playerId) {
        if (playerId != null) {
            states.remove(playerId);
        }
    }

    public void clearAll() {
        states.clear();
    }

    public int trackedPlayerCount() {
        return states.size();
    }

    public static Set<String> normalizeMaterialSet(Set<String> raw) {
        Objects.requireNonNull(raw, "raw");
        return raw.stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toLowerCase(java.util.Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
