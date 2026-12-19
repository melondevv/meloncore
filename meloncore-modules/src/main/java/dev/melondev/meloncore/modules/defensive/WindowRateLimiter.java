package dev.melondev.meloncore.modules.defensive;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small bounded sliding-window rate limiter used for tripwire disarm / break loops.
 */
public final class WindowRateLimiter {

    private final Map<UUID, Deque<Long>> hits = new ConcurrentHashMap<>();
    private volatile long windowMs = 1000L;
    private volatile int maxPerWindow = 2;

    public WindowRateLimiter() {}

    public void configure(long windowMs, int maxPerWindow) {
        this.windowMs = Math.max(50L, windowMs);
        this.maxPerWindow = Math.max(1, maxPerWindow);
    }

    public boolean tryAcquire(UUID playerId, long nowMs, int max, long window) {
        if (playerId == null) {
            return true;
        }
        int safeMax = Math.max(1, max);
        long safeWindow = Math.max(1L, window);
        Deque<Long> deque = hits.computeIfAbsent(playerId, id -> new ArrayDeque<>());
        synchronized (deque) {
            purge(deque, nowMs, safeWindow);
            if (deque.size() >= safeMax) {
                return false;
            }
            deque.addLast(nowMs);
            return true;
        }
    }

    public boolean tryAcquire(UUID playerId, long nowMs) {
        return tryAcquire(playerId, nowMs, maxPerWindow, windowMs);
    }

    public int count(UUID playerId, long nowMs, long window) {
        if (playerId == null) {
            return 0;
        }
        Deque<Long> deque = hits.get(playerId);
        if (deque == null) {
            return 0;
        }
        synchronized (deque) {
            purge(deque, nowMs, Math.max(1L, window));
            return deque.size();
        }
    }

    private void purge(Deque<Long> deque, long nowMs, long window) {
        long cutoff = nowMs - window;
        while (!deque.isEmpty() && deque.peekFirst() <= cutoff) {
            deque.removeFirst();
        }
    }

    public void prune(long nowMs) {
        long window = windowMs;
        hits.entrySet().removeIf(entry -> {
            Deque<Long> deque = entry.getValue();
            synchronized (deque) {
                purge(deque, nowMs, window);
                return deque.isEmpty();
            }
        });
    }

    public void clear(UUID playerId) {
        if (playerId != null) {
            hits.remove(playerId);
        }
    }

    public void clearAll() {
        hits.clear();
    }
}
