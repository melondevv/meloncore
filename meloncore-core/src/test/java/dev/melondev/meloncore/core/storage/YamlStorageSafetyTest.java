package dev.melondev.meloncore.core.storage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class YamlStorageSafetyTest {

    @Test
    void concurrentSavesPreserveFinalOrderedWrite(@TempDir Path tempDir) throws Exception {
        try (YamlFileStore store = new YamlFileStore(Logger.getLogger("test"))) {
            Path target = tempDir.resolve("ordered.yml");
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (int i = 1; i <= 50; i++) {
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.set("counter", i);
                futures.add(store.saveAsync(target, yaml));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);

            YamlConfiguration loaded = store.loadSafe(target);
            assertEquals(50, loaded.getInt("counter"), "Latest write must never be overwritten by an older async write");
        }
    }

    @Test
    void corruptedYamlQuarantinesAndRestoresFromBackup(@TempDir Path tempDir) throws Exception {
        try (YamlFileStore store = new YamlFileStore(Logger.getLogger("test"))) {
            Path target = tempDir.resolve("player.yml");

            YamlConfiguration v1 = new YamlConfiguration();
            v1.set("kills", 12);
            store.saveSync(target, v1);

            YamlConfiguration v2 = new YamlConfiguration();
            v2.set("kills", 15);
            store.saveSync(target, v2); // refreshes .bak with v1

            // Corrupt primary file
            Files.writeString(target, "kills: [unclosed: yaml: :::", StandardCharsets.UTF_8);

            YamlConfiguration recovered = store.loadSafe(target);
            assertEquals(12, recovered.getInt("kills"), "Must recover valid data from .bak");

            long brokenFiles = Files.list(tempDir)
                    .filter(p -> p.getFileName().toString().contains(".broken-"))
                    .count();
            assertEquals(1, brokenFiles, "Corrupted file must be quarantined rather than silently deleted");
        }
    }

    @Test
    void playerDataRepositoryUsesUuidFilesAndEvictsCleanly(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        try (YamlFileStore store = new YamlFileStore(log)) {
            PlayerDataRepository repo = new PlayerDataRepository(tempDir.resolve("players"), store, migrations, 64);
            UUID id = UUID.randomUUID();
            repo.updateAndSave(id, yaml -> yaml.set("homes.base.x", 100.5)).get(5, TimeUnit.SECONDS);
            repo.saveAndEvict(id).get(5, TimeUnit.SECONDS);

            assertEquals(0, repo.cachedCount());
            assertTrue(Files.exists(tempDir.resolve("players").resolve(id + ".yml")));

            YamlConfiguration reloaded = repo.getOrLoad(id);
            assertEquals(100.5, reloaded.getDouble("homes.base.x"));
            assertEquals(id.toString(), reloaded.getString("uuid"));
        }
    }

    @Test
    void migrationCreatesBackupLogsAndUpdatesSchemaVersion(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        Files.writeString(tempDir.resolve("config.yml"), "schema-version: 1\nold-key: hello\n", StandardCharsets.UTF_8);

        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        migrations.register("global", new MigrationRegistry.MigrationStep() {
            @Override public int fromVersion() { return 1; }
            @Override public int toVersion() { return 2; }
            @Override public String description() { return "Rename old-key to new-key"; }
            @Override public void migrate(YamlConfiguration config) {
                config.set("new-key", config.getString("old-key"));
                config.set("old-key", null);
            }
        });

        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("schema-version", 1);
        cfg.set("old-key", "hello");

        assertTrue(migrations.migrateIfNeeded("global", "config.yml", cfg, 2, true));
        assertEquals(2, cfg.getInt("schema-version"));
        assertEquals("hello", cfg.getString("new-key"));
        assertFalse(backups.listBackups().isEmpty(), "Pre-migration backup must exist");
        assertTrue(Files.exists(tempDir.resolve("logs/migrations.log")));
    }

    @Test
    void backupAndRestoreRoundTripPreservesFiles(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        Path target = tempDir.resolve("players/test.yml");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "value: original\n", StandardCharsets.UTF_8);

        Path zip = backups.createBackup("unit");
        Files.writeString(target, "value: overwritten\n", StandardCharsets.UTF_8);

        backups.restoreBackup(zip);
        assertEquals("value: original\n", Files.readString(target, StandardCharsets.UTF_8));
    }
}
