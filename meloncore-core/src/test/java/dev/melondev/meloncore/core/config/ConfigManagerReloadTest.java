package dev.melondev.meloncore.core.config;

import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ConfigManagerReloadTest {

    @Test
    void stagedReloadRollsBackOnInvalidYamlOrDomainError(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);

        try (YamlFileStore store = new YamlFileStore(log)) {
            ConfigManager cm = new ConfigManager(tempDir, store, migrations, name -> null, log);
            cm.registerModuleValidator("combat", cfg -> {
                ValidationResult r = ValidationResult.ok();
                if (cfg.getInt("tag-seconds", 15) < 1) {
                    r.error("tag-seconds must be >= 1");
                }
                return r;
            });

            cm.loadInitial(Set.of("combat"));
            assertTrue(cm.updateModuleSetting("combat", "tag-seconds", 20).isValid());
            store.flushAll(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(20, cm.moduleConfig("combat").getInt("tag-seconds"));

            // Write invalid domain setting directly to disk and reload
            Files.writeString(cm.moduleConfigPath("combat"),
                    "schema-version: 1\nenabled: true\ntag-seconds: -5\n", StandardCharsets.UTF_8);

            ValidationResult failed = cm.stagedReload(Set.of("combat"));
            assertFalse(failed.isValid());
            assertEquals(20, cm.moduleConfig("combat").getInt("tag-seconds"),
                    "Failed reload must preserve the previously working active configuration");

            // Write malformed YAML syntax and reload
            Files.writeString(cm.moduleConfigPath("combat"), "enabled: [broken", StandardCharsets.UTF_8);
            ValidationResult syntaxFailed = cm.stagedReload(Set.of("combat"));
            assertFalse(syntaxFailed.isValid());
            assertEquals(20, cm.moduleConfig("combat").getInt("tag-seconds"));

            // Write valid config and reload
            Files.writeString(cm.moduleConfigPath("combat"),
                    "schema-version: 1\nenabled: true\ntag-seconds: 30\n", StandardCharsets.UTF_8);
            ValidationResult ok = cm.stagedReload(Set.of("combat"));
            assertTrue(ok.isValid());
            assertEquals(30, cm.moduleConfig("combat").getInt("tag-seconds"));
        }
    }
}
