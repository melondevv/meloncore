package dev.melondev.meloncore.core.storage;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Per-UUID player YAML repository stored under {@code plugins/MelonCore/players/<uuid>.yml}.
 * Enforces UUID identity, bounded in-memory caching, atomic per-player serialized async saves,
 * and clean eviction on quit/shutdown.
 */
public class PlayerDataRepository {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    private final Path playersDir;
    private final YamlFileStore fileStore;
    private final MigrationRegistry migrationRegistry;
    private final Map<UUID, YamlConfiguration> cache = new ConcurrentHashMap<>();
    private final int maxCachedEntries;

    public PlayerDataRepository(Path playersDir, YamlFileStore fileStore, MigrationRegistry migrationRegistry, int maxCachedEntries) {
        this.playersDir = Objects.requireNonNull(playersDir, "playersDir").toAbsolutePath().normalize();
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.migrationRegistry = Objects.requireNonNull(migrationRegistry, "migrationRegistry");
        this.maxCachedEntries = Math.max(64, maxCachedEntries);
    }

    public Path fileFor(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return playersDir.resolve(playerId + ".yml");
    }

    public YamlConfiguration getOrLoad(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return cache.computeIfAbsent(playerId, id -> {
            evictIfNeeded();
            Path path = fileFor(id);
            YamlConfiguration yaml = fileStore.loadSafe(path);
            if (!yaml.contains("schema-version")) {
                yaml.set("schema-version", CURRENT_SCHEMA_VERSION);
                yaml.set("uuid", id.toString());
            } else {
                migrationRegistry.migrateIfNeeded("player", id + ".yml", yaml, CURRENT_SCHEMA_VERSION, false);
            }
            return yaml;
        });
    }

    /**
     * Thread-safely mutates a player's YAML document and immediately schedules an ordered atomic async save.
     */
    public CompletableFuture<Void> updateAndSave(UUID playerId, Consumer<YamlConfiguration> mutator) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(mutator, "mutator");
        YamlConfiguration yaml = getOrLoad(playerId);
        synchronized (yaml) {
            mutator.accept(yaml);
            yaml.set("uuid", playerId.toString());
            yaml.set("schema-version", CURRENT_SCHEMA_VERSION);
            yaml.set("updated-at", Instant.now().toString());
            return fileStore.saveAsync(fileFor(playerId), yaml);
        }
    }

    public CompletableFuture<Void> save(UUID playerId) {
        YamlConfiguration yaml = cache.get(playerId);
        if (yaml == null) {
            return CompletableFuture.completedFuture(null);
        }
        synchronized (yaml) {
            yaml.set("updated-at", Instant.now().toString());
            return fileStore.saveAsync(fileFor(playerId), yaml);
        }
    }

    public CompletableFuture<Void> saveAndEvict(UUID playerId) {
        YamlConfiguration yaml = cache.remove(playerId);
        if (yaml == null) {
            return CompletableFuture.completedFuture(null);
        }
        synchronized (yaml) {
            yaml.set("updated-at", Instant.now().toString());
            return fileStore.saveAsync(fileFor(playerId), yaml);
        }
    }

    public void saveAllCached() {
        for (Map.Entry<UUID, YamlConfiguration> entry : cache.entrySet()) {
            YamlConfiguration yaml = entry.getValue();
            synchronized (yaml) {
                fileStore.saveAsync(fileFor(entry.getKey()), yaml);
            }
        }
    }

    public Collection<UUID> listStoredPlayers() throws IOException {
        if (!Files.exists(playersDir)) {
            return java.util.List.of();
        }
        try (Stream<Path> stream = Files.list(playersDir)) {
            return stream
                    .filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.endsWith(".yml"))
                    .map(name -> name.substring(0, name.length() - 4))
                    .map(raw -> {
                        try {
                            return UUID.fromString(raw);
                        } catch (IllegalArgumentException ignored) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
        }
    }

    public int cachedCount() {
        return cache.size();
    }

    private void evictIfNeeded() {
        if (cache.size() >= maxCachedEntries) {
            UUID oldest = cache.keySet().iterator().next();
            if (oldest != null) {
                saveAndEvict(oldest);
            }
        }
    }
}
