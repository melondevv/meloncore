package dev.melondev.meloncore.modules.teleport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-target, thread-safe registry of pending TPA requests with timestamp-based expiry,
 * duplicate/self protection, and per-player toggle preferences. All maps are cleared on quit.
 */
public final class TpaRequestRegistry {

    public enum RequestType {
        TO_TARGET,
        HERE
    }

    public enum CreateResult {
        CREATED,
        SELF,
        TARGET_DISABLED,
        ALREADY_PENDING
    }

    public record TeleportRequest(UUID sender, UUID target, RequestType type, Instant createdAt, Instant expiresAt) {
        public TeleportRequest {
            Objects.requireNonNull(sender, "sender");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }

        public boolean isExpired(Instant now) {
            return !expiresAt.isAfter(now);
        }
    }

    private final Clock clock;
    private final Map<UUID, Map<UUID, TeleportRequest>> incoming = new HashMap<>();
    private final Set<UUID> disabled = new HashSet<>();
    private Duration expiry = Duration.ofSeconds(TeleportConfig.DEFAULT_TPA_EXPIRY_SECONDS);

    public TpaRequestRegistry() {
        this(Clock.systemUTC());
    }

    public TpaRequestRegistry(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public synchronized void setExpirySeconds(int seconds) {
        this.expiry = Duration.ofSeconds(Math.max(1, seconds));
    }

    public synchronized Duration expiry() {
        return expiry;
    }

    public synchronized boolean isTpaDisabled(UUID playerId) {
        return disabled.contains(playerId);
    }

    /**
     * Flips the player's toggle state.
     *
     * @return {@code true} when requests are now disabled, {@code false} when enabled
     */
    public synchronized boolean toggleTpa(UUID playerId) {
        if (disabled.contains(playerId)) {
            disabled.remove(playerId);
            return false;
        }
        disabled.add(playerId);
        return true;
    }

    public synchronized void setTpaDisabled(UUID playerId, boolean disable) {
        if (disable) {
            disabled.add(playerId);
        } else {
            disabled.remove(playerId);
        }
    }

    public synchronized CreateResult create(UUID sender, UUID target, RequestType type) {
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(type, "type");
        if (sender.equals(target)) {
            return CreateResult.SELF;
        }
        Instant now = clock.instant();
        pruneIncoming(target, now);
        if (disabled.contains(target)) {
            return CreateResult.TARGET_DISABLED;
        }
        Map<UUID, TeleportRequest> pendingForTarget = incoming.get(target);
        if (pendingForTarget != null) {
            TeleportRequest existing = pendingForTarget.get(sender);
            if (existing != null && !existing.isExpired(now)) {
                return CreateResult.ALREADY_PENDING;
            }
        }
        TeleportRequest request = new TeleportRequest(sender, target, type, now, now.plus(expiry));
        incoming.computeIfAbsent(target, ignored -> new LinkedHashMap<>()).put(sender, request);
        return CreateResult.CREATED;
    }

    public synchronized Optional<TeleportRequest> latestIncoming(UUID target) {
        pruneIncoming(target, clock.instant());
        Map<UUID, TeleportRequest> pendingForTarget = incoming.get(target);
        if (pendingForTarget == null || pendingForTarget.isEmpty()) {
            return Optional.empty();
        }
        TeleportRequest latest = null;
        for (TeleportRequest candidate : pendingForTarget.values()) {
            if (latest == null || !candidate.createdAt().isBefore(latest.createdAt())) {
                latest = candidate;
            }
        }
        return Optional.ofNullable(latest);
    }

    public synchronized Optional<TeleportRequest> findIncoming(UUID target, UUID sender) {
        pruneIncoming(target, clock.instant());
        Map<UUID, TeleportRequest> pendingForTarget = incoming.get(target);
        if (pendingForTarget == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(pendingForTarget.get(sender));
    }

    public synchronized List<TeleportRequest> incoming(UUID target) {
        pruneIncoming(target, clock.instant());
        Map<UUID, TeleportRequest> pendingForTarget = incoming.get(target);
        if (pendingForTarget == null) {
            return List.of();
        }
        return List.copyOf(new ArrayList<>(pendingForTarget.values()));
    }

    public synchronized Optional<TeleportRequest> removeIncoming(UUID target, UUID sender) {
        pruneIncoming(target, clock.instant());
        Map<UUID, TeleportRequest> pendingForTarget = incoming.get(target);
        if (pendingForTarget == null) {
            return Optional.empty();
        }
        TeleportRequest removed = pendingForTarget.remove(sender);
        if (pendingForTarget.isEmpty()) {
            incoming.remove(target);
        }
        return Optional.ofNullable(removed);
    }

    public synchronized void clearIncoming(UUID target) {
        incoming.remove(target);
    }

    /**
     * Full quit cleanup: removes requests sent by the player, requests addressed to them,
     * and their temporary toggle state.
     */
    public synchronized void removeAllFor(UUID playerId) {
        if (playerId == null) {
            return;
        }
        incoming.remove(playerId);
        var iterator = incoming.entrySet().iterator();
        while (iterator.hasNext()) {
            Map<UUID, TeleportRequest> pendingForTarget = iterator.next().getValue();
            pendingForTarget.remove(playerId);
            if (pendingForTarget.isEmpty()) {
                iterator.remove();
            }
        }
        disabled.remove(playerId);
    }

    public synchronized int pruneExpired() {
        Instant now = clock.instant();
        int removed = 0;
        var iterator = incoming.entrySet().iterator();
        while (iterator.hasNext()) {
            Map<UUID, TeleportRequest> pendingForTarget = iterator.next().getValue();
            var pendingIterator = pendingForTarget.entrySet().iterator();
            while (pendingIterator.hasNext()) {
                if (pendingIterator.next().getValue().isExpired(now)) {
                    pendingIterator.remove();
                    removed++;
                }
            }
            if (pendingForTarget.isEmpty()) {
                iterator.remove();
            }
        }
        return removed;
    }

    public synchronized void clear() {
        incoming.clear();
        disabled.clear();
    }

    private void pruneIncoming(UUID target, Instant now) {
        Map<UUID, TeleportRequest> pendingForTarget = incoming.get(target);
        if (pendingForTarget == null) {
            return;
        }
        pendingForTarget.values().removeIf(request -> request.isExpired(now));
        if (pendingForTarget.isEmpty()) {
            incoming.remove(target);
        }
    }
}
