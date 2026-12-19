package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Persistent per-player kit cooldowns and first-join starter tracking backed by
 * {@code players/<uuid>.yml} ({@code kit-cooldowns.<kitId>} epoch milliseconds and
 * {@code starter-kit-claimed} boolean).
 */
public final class KitCooldownStore {

    public static final String COOLDOWNS_ROOT = "kit-cooldowns";
    public static final String STARTER_CLAIMED_PATH = "starter-kit-claimed";

    private final PlayerDataRepository playerData;
    private final LongSupplier clock;

    public KitCooldownStore(PlayerDataRepository playerData) {
        this(playerData, System::currentTimeMillis);
    }

    public KitCooldownStore(PlayerDataRepository playerData, LongSupplier clock) {
        this.playerData = Objects.requireNonNull(playerData, "playerData");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public static Duration remainingFrom(long expiryEpochMs, long nowMs) {
        long diff = expiryEpochMs - nowMs;
        if (diff <= 0L) {
            return Duration.ZERO;
        }
        return Duration.ofMillis(diff);
    }

    public static long expiryAt(long nowMs, Duration cooldown) {
        if (cooldown == null || cooldown.isZero() || cooldown.isNegative()) {
            return 0L;
        }
        long millis;
        try {
            millis = cooldown.toMillis();
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
        if (millis <= 0L) {
            return 0L;
        }
        if (millis > Long.MAX_VALUE - nowMs) {
            return Long.MAX_VALUE;
        }
        return nowMs + millis;
    }

    public Duration remaining(UUID playerId, String kitId) {
        Objects.requireNonNull(playerId, "playerId");
        Optional<String> id = KitId.normalize(kitId);
        if (id.isEmpty()) {
            return Duration.ZERO;
        }
        YamlConfiguration yaml = playerData.getOrLoad(playerId);
        synchronized (yaml) {
            long expiry = yaml.getLong(COOLDOWNS_ROOT + "." + id.get(), 0L);
            return remainingFrom(expiry, clock.getAsLong());
        }
    }

    public void setCooldown(UUID playerId, String kitId, Duration cooldown) {
        Objects.requireNonNull(playerId, "playerId");
        Optional<String> id = KitId.normalize(kitId);
        if (id.isEmpty()) {
            return;
        }
        long expiry = expiryAt(clock.getAsLong(), cooldown);
        if (expiry <= 0L) {
            return;
        }
        playerData.updateAndSave(playerId, yaml -> yaml.set(COOLDOWNS_ROOT + "." + id.get(), expiry));
    }

    public void clearCooldown(UUID playerId, String kitId) {
        Objects.requireNonNull(playerId, "playerId");
        Optional<String> id = KitId.normalize(kitId);
        if (id.isEmpty()) {
            return;
        }
        playerData.updateAndSave(playerId, yaml -> yaml.set(COOLDOWNS_ROOT + "." + id.get(), null));
    }

    public void clearAllCooldowns(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        playerData.updateAndSave(playerId, yaml -> yaml.set(COOLDOWNS_ROOT, null));
    }

    public boolean isStarterClaimed(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        YamlConfiguration yaml = playerData.getOrLoad(playerId);
        synchronized (yaml) {
            return yaml.getBoolean(STARTER_CLAIMED_PATH, false);
        }
    }

    public void markStarterClaimed(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        playerData.updateAndSave(playerId, yaml -> yaml.set(STARTER_CLAIMED_PATH, true));
    }
}
