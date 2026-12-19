package dev.melondev.meloncore.core.storage;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thread-safe YAML-only storage engine with serialized per-path async write ordering,
 * atomic file writes, corruption quarantine ({@code .broken-<timestamp>}), and {@code .bak} recovery.
 * <p>
 * Callers serialize YAML strings on the owning thread before enqueueing disk IO so
 * no Bukkit state is ever touched from background IO threads.
 */
public class YamlFileStore implements AutoCloseable {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final Logger logger;
    private final ExecutorService ioExecutor;
    private final Map<Path, CompletableFuture<Void>> writeChains = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public YamlFileStore(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.ioExecutor = Executors.newFixedThreadPool(2, runnable -> {
            Thread t = new Thread(runnable, "MelonCore-YamlIO");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Loads a YAML file safely. If malformed, quarantines it as {@code .broken-<timestamp>}
     * and attempts automatic restoration from {@code .bak} before returning an empty configuration.
     */
    public YamlConfiguration loadSafe(Path path) {
        Objects.requireNonNull(path, "path");
        Path normalized = path.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            return new YamlConfiguration();
        }
        try {
            return parseStrict(normalized);
        } catch (IOException | InvalidConfigurationException ex) {
            logger.log(Level.SEVERE, "[MelonCore/Storage] Corrupted YAML detected at " + normalized + ": " + ex.getMessage());
            quarantine(normalized);
            Path bak = AtomicFileWriter.backupPath(normalized);
            if (Files.exists(bak)) {
                try {
                    YamlConfiguration restored = parseStrict(bak);
                    Files.copy(bak, normalized, StandardCopyOption.REPLACE_EXISTING);
                    logger.warning("[MelonCore/Storage] Successfully restored " + normalized.getFileName() + " from .bak copy.");
                    return restored;
                } catch (IOException | InvalidConfigurationException bakEx) {
                    logger.log(Level.SEVERE, "[MelonCore/Storage] Backup copy at " + bak + " was also unreadable: " + bakEx.getMessage());
                }
            }
            return new YamlConfiguration();
        }
    }

    /**
     * Strict YAML parse without quarantine — used by staged config reload validation.
     */
    public YamlConfiguration parseStrict(Path path) throws IOException, InvalidConfigurationException {
        String raw = Files.readString(path, StandardCharsets.UTF_8);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(raw);
        return yaml;
    }

    /**
     * Serializes the configuration immediately on the calling thread and enqueues an atomic async save
     * guaranteed to preserve write order per file path (older writes never overwrite newer snapshots).
     */
    public CompletableFuture<Void> saveAsync(Path path, YamlConfiguration config) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(config, "config");
        String serialized = config.saveToString();
        return saveStringAsync(path, serialized);
    }

    public CompletableFuture<Void> saveStringAsync(Path path, String serializedYaml) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(serializedYaml, "serializedYaml");
        Path normalized = path.toAbsolutePath().normalize();

        if (closed.get()) {
            try {
                AtomicFileWriter.writeUtf8Atomically(normalized, serializedYaml, true);
                return CompletableFuture.completedFuture(null);
            } catch (IOException ex) {
                return CompletableFuture.failedFuture(ex);
            }
        }

        CompletableFuture<Void> next = writeChains.compute(normalized, (key, previous) -> {
            CompletableFuture<Void> base = previous == null
                    ? CompletableFuture.completedFuture(null)
                    : previous.exceptionally(ignored -> null);
            return base.thenRunAsync(() -> {
                try {
                    AtomicFileWriter.writeUtf8Atomically(key, serializedYaml, true);
                } catch (IOException ex) {
                    logger.log(Level.SEVERE, "[MelonCore/Storage] Failed atomic save for " + key, ex);
                    throw new RuntimeException(ex);
                }
            }, ioExecutor);
        });
        next.whenComplete((ignored, err) -> writeChains.remove(normalized, next));
        return next;
    }

    public void saveSync(Path path, YamlConfiguration config) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(config, "config");
        Path normalized = path.toAbsolutePath().normalize();
        awaitPath(normalized, 5, TimeUnit.SECONDS);
        AtomicFileWriter.writeUtf8Atomically(normalized, config.saveToString(), true);
    }

    public void awaitPath(Path path, long timeout, TimeUnit unit) {
        CompletableFuture<Void> chain = writeChains.get(path.toAbsolutePath().normalize());
        if (chain != null) {
            try {
                chain.get(timeout, unit);
            } catch (Exception ex) {
                logger.log(Level.WARNING, "[MelonCore/Storage] Timed out waiting for pending save on " + path, ex);
            }
        }
    }

    public boolean flushAll(long timeout, TimeUnit unit) {
        CompletableFuture<?>[] all = writeChains.values().toArray(new CompletableFuture[0]);
        if (all.length == 0) {
            return true;
        }
        try {
            CompletableFuture.allOf(all).get(timeout, unit);
            return true;
        } catch (Exception ex) {
            logger.log(Level.SEVERE, "[MelonCore/Storage] Error while flushing pending YAML saves", ex);
            return false;
        }
    }

    private void quarantine(Path broken) {
        try {
            Path target = broken.resolveSibling(broken.getFileName().toString() + ".broken-" + TS.format(Instant.now()));
            Files.move(broken, target, StandardCopyOption.REPLACE_EXISTING);
            logger.warning("[MelonCore/Storage] Quarantined corrupted file to " + target.getFileName());
        } catch (IOException ex) {
            logger.log(Level.SEVERE, "[MelonCore/Storage] Failed to quarantine corrupted file " + broken, ex);
        }
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            flushAll(10, TimeUnit.SECONDS);
            ioExecutor.shutdown();
            try {
                if (!ioExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    ioExecutor.shutdownNow();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                ioExecutor.shutdownNow();
            }
        }
    }
}
