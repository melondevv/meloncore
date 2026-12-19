package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * UUID-keyed temporary combat-log ban store persisted in {@code data/combat-bans.yml}.
 * All YAML mutation and serialization happens while holding this store's monitor; disk IO is
 * delegated to the shared serialized async {@link YamlFileStore} queue.
 */
public final class CombatBanStore {

    public record BanRecord(UUID playerId, String playerName, Instant expiresAt, String reason) {
        public long remainingSeconds(Instant now) {
            long ms = expiresAt.toEpochMilli() - now.toEpochMilli();
            return ms <= 0 ? 0 : (ms + 999) / 1000;
        }
    }

    private static final String ROOT = "bans";

    private final Path path;
    private final YamlFileStore fileStore;
    private final YamlConfiguration yaml;

    public CombatBanStore(Path path, YamlFileStore fileStore) {
        this.path = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.yaml = fileStore.loadSafe(this.path);
    }

    public Path path() {
        return path;
    }

    public synchronized void put(UUID playerId, String playerName, Instant expiresAt, String reason) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(expiresAt, "expiresAt");
        String base = basePath(playerId);
        yaml.set(base + ".name", playerName == null ? "" : playerName);
        yaml.set(base + ".reason", reason == null || reason.isBlank() ? "Combat logging" : reason);
        yaml.set(base + ".expires-at", expiresAt.toEpochMilli());
        yaml.set(base + ".created-at", Instant.now().toEpochMilli());
        fileStore.saveAsync(path, yaml);
    }

    /** Returns the active ban record without modifying the file. */
    public synchronized Optional<BanRecord> activeBan(UUID playerId, Instant now) {
        if (playerId == null) {
            return Optional.empty();
        }
        BanRecord record = readRecord(playerId);
        if (record == null) {
            return Optional.empty();
        }
        if (!record.expiresAt().isAfter(now)) {
            return Optional.empty();
        }
        return Optional.of(record);
    }

    /**
     * Removes and returns an expired ban record (if present), scheduling an async save.
     * Used on join to notify staff after an expired combat-log ban.
     */
    public synchronized Optional<BanRecord> consumeExpired(UUID playerId, Instant now) {
        if (playerId == null) {
            return Optional.empty();
        }
        BanRecord record = readRecord(playerId);
        if (record == null) {
            return Optional.empty();
        }
        if (record.expiresAt().isAfter(now)) {
            return Optional.empty();
        }
        removeInternal(playerId);
        return Optional.of(record);
    }

    public synchronized boolean hasAnyRecord(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        return readRecord(playerId) != null;
    }

    public synchronized void remove(UUID playerId) {
        if (playerId == null) {
            return;
        }
        if (readRecord(playerId) != null) {
            removeInternal(playerId);
        }
    }

    private void removeInternal(UUID playerId) {
        yaml.set(basePath(playerId), null);
        fileStore.saveAsync(path, yaml);
    }

    private BanRecord readRecord(UUID playerId) {
        String base = basePath(playerId);
        if (!(yaml.get(base) instanceof ConfigurationSection section)) {
            return null;
        }
        long expiresAt = section.getLong("expires-at", 0L);
        if (expiresAt <= 0L) {
            return null;
        }
        String name = section.getString("name", "");
        String reason = section.getString("reason", "Combat logging");
        return new BanRecord(playerId, name, Instant.ofEpochMilli(expiresAt), reason);
    }

    private static String basePath(UUID playerId) {
        return ROOT + "." + playerId;
    }
}
