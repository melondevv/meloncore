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
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Per-UUID player YAML repository stored under {@code plugins/MelonCore/players/<uuid>.yml}.
 * Enforces UUID identity, bounded LRU-approximated caching (never mutating the map inside
 * {@code computeIfAbsent}), write-fence coherence across eviction/reloads, atomic serialized
 * async saves, and thread-safe synchronized reads/mutations.
 */
public class PlayerDataRepository {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    private final Path playersDir;
    private final YamlFileStore fileStore;
    private final MigrationRegistry migrationRegistry;
    private final Map<UUID, YamlConfiguration> cache = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAccessNanos = new ConcurrentHashMap<>();
    private volatile int maxCachedEntries;

    public PlayerDataRepository(Path playersDir, YamlFileStore fileStore, MigrationRegistry migrationRegistry, int maxCachedEntries) {
        this.playersDir = Objects.requireNonNull(playersDir, "playersDir").toAbsolutePath().normalize();
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.migrationRegistry = Objects.requireNonNull(migrationRegistry, "migrationRegistry");
        this.maxCachedEntries = Math.max(64, maxCachedEntries);
    }

    public void setMaxCachedEntries(int maxCachedEntries) {
        this.maxCachedEntries = Math.max(64, maxCachedEntries);
        evictIfNeeded();
    }

    public int maxCachedEntries() {
        return maxCachedEntries;
    }

    public Path fileFor(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return playersDir.resolve(playerId + ".yml");
    }

    public YamlConfiguration getOrLoad(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        YamlConfiguration existing = cache.get(playerId);
        if (existing != null) {
            lastAccessNanos.put(playerId, System.nanoTime());
            return existing;
        }

        evictIfNeeded();

        // Ensure any in-flight async save for this UUID has landed on disk before reloading
        Path path = fileFor(playerId);
        fileStore.awaitPath(path, 5, TimeUnit.SECONDS);

        YamlConfiguration loaded = fileStore.loadSafe(path);
        if (!loaded.contains("schema-version")) {
            loaded.set("schema-version", CURRENT_SCHEMA_VERSION);
            loaded.set("uuid", playerId.toString());
        } else {
            migrationRegistry.migrateIfNeeded("player", playerId + ".yml", loaded, CURRENT_SCHEMA_VERSION, false);
        }

        YamlConfiguration raced = cache.putIfAbsent(playerId, loaded);
        lastAccessNanos.put(playerId, System.nanoTime());
        return raced != null ? raced : loaded;
    }

    /**
     * Thread-safely reads from a player's YAML document under the same per-document lock used by writers.
     */
    public <T> T read(UUID playerId, Function<YamlConfiguration, T> reader) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(reader, "reader");
        YamlConfiguration yaml = getOrLoad(playerId);
        synchronized (yaml) {
            return reader.apply(yaml);
        }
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

    /**
     * Enqueues the final atomic save into {@link YamlFileStore} first, then removes the cache entry.
     * Because {@link #getOrLoad(UUID)} always awaits any in-flight path write before reading disk,
     * an immediate reload after eviction is strictly linearizable and can never read stale YAML.
     */
    public CompletableFuture<Void> saveAndEvict(UUID playerId) {
        YamlConfiguration yaml = cache.get(playerId);
        if (yaml == null) {
            lastAccessNanos.remove(playerId);
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> writeFuture;
        synchronized (yaml) {
            yaml.set("updated-at", Instant.now().toString());
            writeFuture = fileStore.saveAsync(fileFor(playerId), yaml);
        }
        cache.remove(playerId, yaml);
        lastAccessNanos.remove(playerId);
        return writeFuture;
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
        int limit = maxCachedEntries;
        while (cache.size() >= limit) {
            UUID lruKey = null;
            long oldestTs = Long.MAX_VALUE;
            for (UUID candidate : cache.keySet()) {
                long ts = lastAccessNanos.getOrDefault(candidate, 0L);
                if (ts < oldestTs) {
                    oldestTs = ts;
                    lruKey = candidate;
                }
            }
            if (lruKey == null) {
                break;
            }
            YamlConfiguration removed = cache.remove(lruKey);
            lastAccessNanos.remove(lruKey);
            if (removed != null) {
                synchronized (removed) {
                    fileStore.saveAsync(fileFor(lruKey), removed);
                }
            }
        }
    }
}
