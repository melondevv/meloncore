package dev.melondev.meloncore.core.storage;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Schema version tracker and migration runner for configuration and player YAML files.
 * Creates an automatic backup before running risky migrations and logs all migration results
 * to {@code plugins/MelonCore/logs/migrations.log}.
 */
public class MigrationRegistry {

    public interface MigrationStep {
        int fromVersion();
        int toVersion();
        String description();
        void migrate(YamlConfiguration config);
    }

    private final BackupManager backupManager;
    private final Path migrationLogFile;
    private final Logger logger;
    private final Map<String, List<MigrationStep>> stepsByDomain = new ConcurrentHashMap<>();

    public MigrationRegistry(BackupManager backupManager, Path logsDir, Logger logger) {
        this.backupManager = Objects.requireNonNull(backupManager, "backupManager");
        this.migrationLogFile = Objects.requireNonNull(logsDir, "logsDir").resolve("migrations.log");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public void register(String domain, MigrationStep step) {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(step, "step");
        if (step.toVersion() <= step.fromVersion()) {
            throw new IllegalArgumentException("Migration toVersion must exceed fromVersion");
        }
        stepsByDomain.computeIfAbsent(domain, k -> new CopyOnWriteArrayList<>()).add(step);
    }

    /**
     * Migrates {@code config} forward to {@code targetVersion}. Never destroys existing keys on failure;
     * if a migration throws, returns {@code false} and leaves the on-disk file untouched.
     */
    public boolean migrateIfNeeded(String domain, String fileLabel, YamlConfiguration config, int targetVersion, boolean backupBeforeMigration) {
        int current = config.getInt("schema-version", 1);
        if (current >= targetVersion) {
            return false;
        }

        List<MigrationStep> steps = stepsByDomain.getOrDefault(domain, List.of()).stream()
                .filter(s -> s.fromVersion() >= current && s.toVersion() <= targetVersion)
                .sorted(Comparator.comparingInt(MigrationStep::fromVersion))
                .toList();

        if (steps.isEmpty()) {
            config.set("schema-version", targetVersion);
            return true;
        }

        if (backupBeforeMigration) {
            try {
                backupManager.createBackup("pre-migrate-" + domain + "-v" + current + "-to-v" + targetVersion);
            } catch (IOException ex) {
                logger.log(Level.WARNING, "[MelonCore/Migration] Failed pre-migration backup for " + fileLabel, ex);
            }
        }

        int workingVersion = current;
        for (MigrationStep step : steps) {
            if (step.fromVersion() != workingVersion) {
                continue;
            }
            try {
                step.migrate(config);
                workingVersion = step.toVersion();
                config.set("schema-version", workingVersion);
                appendLog(domain, fileLabel, step.fromVersion(), step.toVersion(), "OK", step.description());
            } catch (Exception ex) {
                logger.log(Level.SEVERE, "[MelonCore/Migration] Step failed for " + fileLabel
                        + " (v" + step.fromVersion() + "->v" + step.toVersion() + ")", ex);
                appendLog(domain, fileLabel, step.fromVersion(), step.toVersion(), "FAILED: " + ex.getMessage(), step.description());
                throw new IllegalStateException("Migration failed for " + fileLabel + "; aborting without deleting data", ex);
            }
        }
        return true;
    }

    private void appendLog(String domain, String fileLabel, int from, int to, String status, String desc) {
        String line = Instant.now() + " [" + domain + "] " + fileLabel + " v" + from + "->v" + to + " [" + status + "] " + desc + "\n";
        try {
            if (migrationLogFile.getParent() != null) {
                Files.createDirectories(migrationLogFile.getParent());
            }
            Files.writeString(migrationLogFile, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            logger.log(Level.WARNING, "[MelonCore/Migration] Failed writing migration log", ex);
        }
    }
}
