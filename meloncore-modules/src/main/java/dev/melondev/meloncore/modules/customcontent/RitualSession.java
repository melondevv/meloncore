package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Material;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure state machine for a single active altar ritual. Transitions are synchronized and
 * idempotent so completion and cancellation can never both refund and reward the same ritual.
 */
public final class RitualSession {

    public enum State { RUNNING, COMPLETED, CANCELLED }

    private final String altarId;
    private final UUID playerId;
    private final int totalTicks;
    private final int intervalTicks;
    private final Map<Material, Integer> consumed;
    private int elapsedTicks;
    private State state = State.RUNNING;

    public RitualSession(String altarId, UUID playerId, int totalTicks, int intervalTicks, Map<Material, Integer> consumed) {
        this.altarId = Objects.requireNonNull(altarId, "altarId");
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        if (totalTicks <= 0) {
            throw new IllegalArgumentException("totalTicks must be positive");
        }
        if (intervalTicks <= 0) {
            throw new IllegalArgumentException("intervalTicks must be positive");
        }
        this.totalTicks = totalTicks;
        this.intervalTicks = intervalTicks;
        Map<Material, Integer> copy = new LinkedHashMap<>();
        if (consumed != null) {
            for (Map.Entry<Material, Integer> entry : consumed.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        this.consumed = Collections.unmodifiableMap(copy);
    }

    /**
     * Advances the ritual clock by one configured interval.
     *
     * @return the resulting state after the tick
     */
    public synchronized State advance() {
        if (state != State.RUNNING) {
            return state;
        }
        elapsedTicks = Math.min(totalTicks, elapsedTicks + intervalTicks);
        if (elapsedTicks >= totalTicks) {
            state = State.COMPLETED;
        }
        return state;
    }

    /**
     * Cancels a running ritual. Returns {@code true} only on the first transition out of RUNNING.
     */
    public synchronized boolean cancel() {
        if (state != State.RUNNING) {
            return false;
        }
        state = State.CANCELLED;
        return true;
    }

    public synchronized State state() {
        return state;
    }

    public synchronized boolean isRunning() {
        return state == State.RUNNING;
    }

    public synchronized int elapsedTicks() {
        return elapsedTicks;
    }

    public synchronized int remainingTicks() {
        return Math.max(0, totalTicks - elapsedTicks);
    }

    public synchronized double progress() {
        return totalTicks <= 0 ? 1.0D : Math.min(1.0D, (double) elapsedTicks / (double) totalTicks);
    }

    public String altarId() {
        return altarId;
    }

    public UUID playerId() {
        return playerId;
    }

    public int totalTicks() {
        return totalTicks;
    }

    public int intervalTicks() {
        return intervalTicks;
    }

    public Map<Material, Integer> consumed() {
        return consumed;
    }
}
