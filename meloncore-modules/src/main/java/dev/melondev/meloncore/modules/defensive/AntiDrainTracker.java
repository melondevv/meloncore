package dev.melondev.meloncore.modules.defensive;

import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded tracking of recently placed fluid source blocks so another player cannot
 * immediately scoop/drain them. Entries expire, are bounded by max size, and are
 * cleaned periodically and on quit/disable.
 */
public final class AntiDrainTracker {

    private record Protection(UUID placer, long placedAtMs) {}

    private final LinkedHashMap<String, Protection> placed = new LinkedHashMap<>();
    private volatile long protectWindowMs = 30_000L;
    private volatile int maxEntries = 4096;

    public AntiDrainTracker() {}

    public void configure(long protectWindowMs, int maxEntries) {
        this.protectWindowMs = Math.max(1000L, protectWindowMs);
        this.maxEntries = Math.max(16, maxEntries);
        synchronized (placed) {
            pruneLocked(System.currentTimeMillis());
            trimToMaxLocked();
        }
    }

    public synchronized void recordPlacement(UUID placer, String worldName, int x, int y, int z, long nowMs) {
        if (placer == null) {
            return;
        }
        String key = key(worldName, x, y, z);
        synchronized (placed) {
            pruneLocked(nowMs);
            placed.put(key, new Protection(placer, nowMs));
            trimToMaxLocked();
        }
    }

    public synchronized boolean isProtectedFrom(UUID actor, String worldName, int x, int y, int z, long nowMs) {
        String key = key(worldName, x, y, z);
        synchronized (placed) {
            Protection protection = placed.get(key);
            if (protection == null) {
                return false;
            }
            if (nowMs - protection.placedAtMs() > protectWindowMs) {
                placed.remove(key);
                return false;
            }
            return actor == null || !protection.placer().equals(actor);
        }
    }

    private void pruneLocked(long nowMs) {
        Iterator<Map.Entry<String, Protection>> it = placed.entrySet().iterator();
        while (it.hasNext()) {
            Protection p = it.next().getValue();
            if (nowMs - p.placedAtMs() > protectWindowMs) {
                it.remove();
            }
        }
    }

    private void trimToMaxLocked() {
        Iterator<Map.Entry<String, Protection>> it = placed.entrySet().iterator();
        while (placed.size() > maxEntries && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    public synchronized void prune(long nowMs) {
        synchronized (placed) {
            pruneLocked(nowMs);
        }
    }

    public synchronized void removePlacedBy(UUID placer) {
        if (placer == null) {
            return;
        }
        synchronized (placed) {
            placed.entrySet().removeIf(entry -> entry.getValue().placer().equals(placer));
        }
    }

    public synchronized void clearAll() {
        synchronized (placed) {
            placed.clear();
        }
    }

    public synchronized int trackedCount() {
        synchronized (placed) {
            return placed.size();
        }
    }

    private static String key(String worldName, int x, int y, int z) {
        return (worldName == null ? "" : worldName) + ':' + x + ':' + y + ':' + z;
    }
}
