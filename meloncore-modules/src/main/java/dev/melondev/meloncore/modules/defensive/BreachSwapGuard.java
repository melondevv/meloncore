package dev.melondev.meloncore.modules.defensive;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks hotbar slot switches and flags attacks that arrive inside the configured
 * swap window after a weapon fingerprint (material / enchantments such as Breach)
 * changed. Bounded per-player map cleaned on quit, periodically, and on disable.
 */
public final class BreachSwapGuard {

    public record AttackCheck(boolean violation, long elapsedMs, boolean changedOnSwap, boolean fingerprintMismatch) {
        public static AttackCheck ok(long elapsedMs) {
            return new AttackCheck(false, elapsedMs, false, false);
        }
    }

    private record SwapRecord(String previousFingerprint, String newFingerprint, long swapAtMs) {}

    private final Map<UUID, SwapRecord> records = new ConcurrentHashMap<>();
    private volatile long windowMs = 80L;

    public BreachSwapGuard() {}

    public void configure(long windowMs) {
        this.windowMs = Math.max(1L, Math.min(1000L, windowMs));
    }

    public long windowMs() {
        return windowMs;
    }

    public void recordSlotChange(UUID playerId, String previousFingerprint, String newFingerprint, long nowMs) {
        if (playerId == null) {
            return;
        }
        records.put(playerId, new SwapRecord(
                previousFingerprint == null ? "empty" : previousFingerprint,
                newFingerprint == null ? "empty" : newFingerprint,
                nowMs
        ));
    }

    public AttackCheck evaluateAttack(UUID playerId, String currentFingerprint, long nowMs) {
        if (playerId == null) {
            return AttackCheck.ok(0L);
        }
        SwapRecord record = records.get(playerId);
        if (record == null) {
            return AttackCheck.ok(0L);
        }
        long elapsed = Math.max(0L, nowMs - record.swapAtMs());
        if (elapsed > windowMs) {
            return AttackCheck.ok(elapsed);
        }
        String current = currentFingerprint == null ? "empty" : currentFingerprint;
        boolean changedOnSwap = !Objects.equals(record.previousFingerprint(), record.newFingerprint());
        boolean mismatch = !Objects.equals(record.newFingerprint(), current);
        if (!changedOnSwap && !mismatch) {
            return AttackCheck.ok(elapsed);
        }
        return new AttackCheck(true, elapsed, changedOnSwap, mismatch);
    }

    public void prune(long nowMs) {
        long cutoff = nowMs - Math.max(windowMs, 1000L);
        records.entrySet().removeIf(entry -> entry.getValue().swapAtMs() < cutoff);
    }

    public void clear(UUID playerId) {
        if (playerId != null) {
            records.remove(playerId);
        }
    }

    public void clearAll() {
        records.clear();
    }

    public int trackedCount() {
        return records.size();
    }
}
