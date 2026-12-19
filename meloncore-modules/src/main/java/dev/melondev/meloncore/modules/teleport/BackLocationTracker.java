package dev.melondev.meloncore.modules.teleport;

import org.bukkit.Location;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bounded per-player store of the most recent pre-teleport or death location used by {@code /back}.
 * Locations are cloned on write and read so callers can never mutate stored state.
 */
public final class BackLocationTracker {

    private final int maxEntries;
    private final Map<UUID, Location> locations = new LinkedHashMap<>();

    public BackLocationTracker(int maxEntries) {
        this.maxEntries = Math.max(1, maxEntries);
    }

    public synchronized void record(UUID playerId, Location location) {
        if (playerId == null || location == null || location.getWorld() == null) {
            return;
        }
        locations.remove(playerId);
        locations.put(playerId, location.clone());
        while (locations.size() > maxEntries) {
            Iterator<UUID> iterator = locations.keySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            iterator.next();
            iterator.remove();
        }
    }

    public synchronized Optional<Location> peek(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        Location stored = locations.get(playerId);
        return stored == null ? Optional.empty() : Optional.of(stored.clone());
    }

    public synchronized Optional<Location> consume(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        Location removed = locations.remove(playerId);
        return removed == null ? Optional.empty() : Optional.of(removed.clone());
    }

    /**
     * Removes the stored location only when it still matches the expected location
     * (same world and exact coordinates), preventing a stale warmup from clearing newer data.
     */
    public synchronized boolean consumeIfMatches(UUID playerId, Location expected) {
        if (playerId == null || expected == null) {
            return false;
        }
        Location stored = locations.get(playerId);
        if (stored == null || !sameLocation(stored, expected)) {
            return false;
        }
        locations.remove(playerId);
        return true;
    }

    public synchronized void clear(UUID playerId) {
        if (playerId != null) {
            locations.remove(playerId);
        }
    }

    public synchronized void clearAll() {
        locations.clear();
    }

    public synchronized int size() {
        return locations.size();
    }

    public int maxEntries() {
        return maxEntries;
    }

    private static boolean sameLocation(Location first, Location second) {
        if (first.getWorld() == null || second.getWorld() == null) {
            return false;
        }
        return first.getWorld().getName().equals(second.getWorld().getName())
                && Double.compare(first.getX(), second.getX()) == 0
                && Double.compare(first.getY(), second.getY()) == 0
                && Double.compare(first.getZ(), second.getZ()) == 0;
    }

    @Override
    public String toString() {
        return "BackLocationTracker{size=" + size() + ", maxEntries=" + maxEntries + "}";
    }
}
