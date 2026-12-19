package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.api.event.MelonCombatTagEvent;
import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import org.bukkit.entity.Player;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Thread-safe combat tag state store with injectable clock and event dispatcher.
 * <p>
 * Tags are stored per player UUID with monotonic expiry extension so a shorter tag never
 * accidentally truncates an active longer tag. Expiry is evaluated lazily on access and by
 * the module's per-player entity expiry task (no global idle loop).
 */
public final class CombatTagService {

    public interface TagListener {
        void onTagged(CombatTagSnapshot snapshot);

        void onUntagged(UUID playerId);
    }

    /** Publishes a tag event; returns true when a listener cancelled it. */
    @FunctionalInterface
    public interface TagEventPublisher {
        boolean publishCancelled(MelonCombatTagEvent event);
    }

    private record TagEntry(
            UUID playerId,
            UUID opponentId,
            Instant startedAt,
            Instant expiresAt,
            String reason
    ) {
        CombatTagSnapshot snapshot() {
            return new CombatTagSnapshot(playerId, opponentId, expiresAt, reason);
        }

        boolean isExpired(Instant now) {
            return !expiresAt.isAfter(now);
        }
    }

    private final Clock clock;
    private final Function<UUID, Player> playerLookup;
    private final TagEventPublisher eventPublisher;
    private final Map<UUID, TagEntry> tags = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<TagListener> listeners = new CopyOnWriteArrayList<>();

    public CombatTagService(Clock clock, Function<UUID, Player> playerLookup, TagEventPublisher eventPublisher) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.playerLookup = Objects.requireNonNull(playerLookup, "playerLookup");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher");
    }

    public void addListener(TagListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public void removeListener(TagListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public Instant now() {
        return clock.instant();
    }

    /**
     * Fires the cancellable {@link MelonCombatTagEvent} and tags the player when not cancelled.
     *
     * @return true when the tag was applied
     */
    public boolean tag(Player player, UUID opponentId, Duration duration, String reason) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(reason, "reason");
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("duration must be positive");
        }
        Instant now = clock.instant();
        MelonCombatTagEvent event = new MelonCombatTagEvent(player, opponentId, duration, reason);
        if (eventPublisher.publishCancelled(event)) {
            return false;
        }
        Duration effectiveDuration = event.getDuration();
        if (effectiveDuration == null || effectiveDuration.isZero() || effectiveDuration.isNegative()) {
            return false;
        }
        Instant requestedExpiry = now.plus(effectiveDuration);
        String effectiveReason = event.getReason();
        UUID playerId = player.getUniqueId();

        AtomicReference<TagEntry> stored = new AtomicReference<>();
        tags.compute(playerId, (id, existing) -> {
            Instant expiresAt = requestedExpiry;
            Instant startedAt = now;
            if (existing != null && !existing.isExpired(now)) {
                if (existing.expiresAt().isAfter(expiresAt)) {
                    expiresAt = existing.expiresAt();
                    startedAt = existing.startedAt();
                }
            }
            TagEntry updated = new TagEntry(id, opponentId, startedAt, expiresAt, effectiveReason);
            stored.set(updated);
            return updated;
        });
        TagEntry entry = stored.get();
        if (entry != null) {
            CombatTagSnapshot snapshot = entry.snapshot();
            for (TagListener listener : listeners) {
                safeOnTagged(listener, snapshot);
            }
        }
        return entry != null;
    }

    /**
     * API entry point: resolves the online player (if any), fires the event when online, and tags.
     */
    public boolean tagById(UUID playerId, UUID opponentId, Duration duration, String reason) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(reason, "reason");
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("duration must be positive");
        }
        Player player = playerLookup.apply(playerId);
        if (player != null) {
            return tag(player, opponentId, duration, reason);
        }
        Instant now = clock.instant();
        Instant requestedExpiry = now.plus(duration);
        AtomicReference<TagEntry> stored = new AtomicReference<>();
        tags.compute(playerId, (id, existing) -> {
            Instant expiresAt = requestedExpiry;
            Instant startedAt = now;
            if (existing != null && !existing.isExpired(now) && existing.expiresAt().isAfter(expiresAt)) {
                expiresAt = existing.expiresAt();
                startedAt = existing.startedAt();
            }
            TagEntry updated = new TagEntry(id, opponentId, startedAt, expiresAt, reason);
            stored.set(updated);
            return updated;
        });
        return stored.get() != null;
    }

    public boolean untag(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        TagEntry removed = tags.remove(playerId);
        if (removed == null) {
            return false;
        }
        for (TagListener listener : listeners) {
            safeOnUntagged(listener, playerId);
        }
        return true;
    }

    public boolean isInCombat(UUID playerId) {
        return getTag(playerId).isPresent();
    }

    public Optional<CombatTagSnapshot> getTag(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        TagEntry entry = tags.get(playerId);
        if (entry == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        if (entry.isExpired(now)) {
            if (tags.remove(playerId, entry)) {
                for (TagListener listener : listeners) {
                    safeOnUntagged(listener, playerId);
                }
            }
            return Optional.empty();
        }
        return Optional.of(entry.snapshot());
    }

    public Optional<CombatTagSnapshot> getTagUnchecked(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        TagEntry entry = tags.get(playerId);
        return entry == null ? Optional.empty() : Optional.of(entry.snapshot());
    }

    /**
     * Remaining fraction in [0, 1] of the longest active tag, used for BossBar progress.
     */
    public float remainingFraction(UUID playerId, Instant now) {
        if (playerId == null || now == null) {
            return 0f;
        }
        TagEntry entry = tags.get(playerId);
        if (entry == null) {
            return 0f;
        }
        long totalMs = entry.expiresAt().toEpochMilli() - entry.startedAt().toEpochMilli();
        if (totalMs <= 0) {
            return 0f;
        }
        long remainingMs = entry.expiresAt().toEpochMilli() - now.toEpochMilli();
        if (remainingMs <= 0) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, (float) remainingMs / (float) totalMs));
    }

    public Set<UUID> taggedIds() {
        return Set.copyOf(tags.keySet());
    }

    public int activeCount() {
        Instant now = clock.instant();
        int count = 0;
        for (Map.Entry<UUID, TagEntry> entry : tags.entrySet()) {
            if (!entry.getValue().isExpired(now)) {
                count++;
            }
        }
        return count;
    }

    public void clear() {
        tags.clear();
    }

    private static void safeOnTagged(TagListener listener, CombatTagSnapshot snapshot) {
        try {
            listener.onTagged(snapshot);
        } catch (Throwable ignored) {
            // Listener failure must never break combat tag state
        }
    }

    private static void safeOnUntagged(TagListener listener, UUID playerId) {
        try {
            listener.onUntagged(playerId);
        } catch (Throwable ignored) {
            // Listener failure must never break combat tag state
        }
    }
}
