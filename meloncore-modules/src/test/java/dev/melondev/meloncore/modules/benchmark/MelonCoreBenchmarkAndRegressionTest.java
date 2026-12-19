package dev.melondev.meloncore.modules.benchmark;

import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.MelonMenuHolder;
import dev.melondev.meloncore.core.gui.StorageMenu;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import dev.melondev.meloncore.modules.combat.CombatConfig;
import dev.melondev.meloncore.modules.combat.CombatRestrictions;
import dev.melondev.meloncore.modules.defensive.AntiAltService;
import dev.melondev.meloncore.modules.defensive.BreachSwapGuard;
import dev.melondev.meloncore.modules.defensive.SeedCommandFilter;
import dev.melondev.meloncore.modules.restrictions.RestrictionsConfig;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Phase 7 regression tests for every BLOCKER/HIGH audit defect plus measured micro-benchmarks
 * recording real latency & throughput across core MelonCore modules.
 */
class MelonCoreBenchmarkAndRegressionTest {

    @Test
    void regressionBlk01UpdateModuleSettingImmediatelyVisibleToStagedReload(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("reg-blk01");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        try (YamlFileStore store = new YamlFileStore(log)) {
            ConfigManager cm = new ConfigManager(tempDir, store, migrations, n -> null, log);
            cm.loadInitial(Set.of("combat"));
            assertTrue(cm.updateModuleSetting("combat", "enabled", false).isValid());

            // Immediate reload right after updateModuleSetting MUST NOT revert to old disk value
            ValidationResult reload = cm.stagedReload(Set.of("combat"));
            assertTrue(reload.isValid());
            assertFalse(cm.isModuleEnabled("combat"), "BLK-01 regression: stagedReload must see just-saved setting");
        }
    }

    @Test
    void regressionBlk02SaveAndEvictThenImmediateReloadNeverReadsStaleYaml(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("reg-blk02");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        try (YamlFileStore store = new YamlFileStore(log)) {
            PlayerDataRepository repo = new PlayerDataRepository(tempDir.resolve("players"), store, migrations, 64);
            UUID id = UUID.randomUUID();
            repo.updateAndSave(id, y -> y.set("stats.kills", 1)).get(5, TimeUnit.SECONDS);
            repo.updateAndSave(id, y -> y.set("stats.kills", 42));
            repo.saveAndEvict(id);

            // Immediately reload without sleeping
            int kills = repo.read(id, y -> y.getInt("stats.kills", 0));
            assertEquals(42, kills, "BLK-02 regression: immediate reload after saveAndEvict must observe latest write");
        }
    }

    @Test
    void regressionB01RestrictionsSoundParseNeverThrowsLinkageError() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("enabled", true);
        y.set("deaths.sound.enabled", true);
        y.set("deaths.sound.name", "ENTITY_PLAYER_DEATH");
        ValidationResult res = RestrictionsConfig.validate(y);
        assertTrue(res.isValid(), "B-01 regression: Registry-based sound resolution must not throw LinkageError");
        assertNotNull(RestrictionsConfig.from(y));
    }

    @Test
    void regressionH01StorageMenuTemplateSafeModeEnabledByDefault() {
        MessageService messages = mock(MessageService.class);
        StorageMenu menu = new StorageMenu(
                Component.text("Kit Edit"), "meloncore.kit.admin", messages, List.of(), items -> {}, () -> {});
        assertTrue(menu.isTemplateSafeMode(), "H-01 regression: StorageMenu must default to template-safe mode");
        assertTrue(menu.isEditableSlot(0));
        assertFalse(menu.isEditableSlot(45));
    }

    @Test
    void benchmarkMajorModulesMeasuredLatencyAndThroughput(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("bench");
        long memBefore = usedMemoryBytes();

        // 1. Permission explicit bypass hot-path (50,000 checks)
        PermissionService perms = new PermissionService();
        Player op = mock(Player.class);
        when(op.hasPermission("meloncore.restrictions.bypass")).thenReturn(true);
        when(op.isPermissionSet("meloncore.restrictions.bypass")).thenReturn(false);
        long t0 = System.nanoTime();
        for (int i = 0; i < 50_000; i++) {
            assertFalse(perms.hasExplicitBypass(op, "meloncore.restrictions.bypass", false));
        }
        double permUs = (System.nanoTime() - t0) / 50_000_000.0;

        // 2. Combat command filter hot-path (50,000 checks)
        Set<String> blockedCmds = Set.of("home", "spawn", "tp", "tpa", "warp", "back", "rtp");
        long t1 = System.nanoTime();
        for (int i = 0; i < 50_000; i++) {
            assertTrue(CombatRestrictions.isCommandBlocked(
                    CombatConfig.CommandMode.BLACKLIST, blockedCmds, "/essentials:home base"));
        }
        double combatCmdUs = (System.nanoTime() - t1) / 50_000_000.0;

        // 3. Defensive BreachSwapGuard + SeedCommandFilter hot-path (50,000 checks)
        BreachSwapGuard breach = new BreachSwapGuard();
        breach.configure(80L);
        UUID p = UUID.randomUUID();
        long t2 = System.nanoTime();
        for (int i = 0; i < 50_000; i++) {
            breach.recordSlotChange(p, "SWORD", "MACE", i * 10L);
            assertTrue(breach.evaluateAttack(p, "MACE", i * 10L + 5L).violation());
            assertTrue(SeedCommandFilter.isBlocked("/minecraft:seed", Set.of("seed", "locate", "locatebiome")));
        }
        double defensiveUs = (System.nanoTime() - t2) / 50_000_000.0;

        // 4. Atomic YAML async write throughput (200 player files)
        long t3 = System.nanoTime();
        try (YamlFileStore store = new YamlFileStore(log)) {
            Path players = tempDir.resolve("bench-players");
            for (int i = 0; i < 200; i++) {
                YamlConfiguration y = new YamlConfiguration();
                y.set("uuid", UUID.randomUUID().toString());
                y.set("stats.kills", i);
                store.saveAsync(players.resolve("p-" + i + ".yml"), y);
            }
            assertTrue(store.flushAll(15, TimeUnit.SECONDS));
        }
        double yamlMsTotal = (System.nanoTime() - t3) / 1_000_000.0;
        double yamlPerSec = 200.0 / (yamlMsTotal / 1000.0);

        // 5. Anti-Alt HMAC-SHA256 hashing throughput (5,000 evaluations)
        try (YamlFileStore store = new YamlFileStore(log)) {
            AntiAltService antiAlt = new AntiAltService(tempDir.resolve("anti-alt.yml"), store);
            antiAlt.load();
            long t4 = System.nanoTime();
            for (int i = 0; i < 5_000; i++) {
                assertNotNull(antiAlt.hashIp("198.51.100." + (i % 250)));
            }
            double hmacUs = (System.nanoTime() - t4) / 5_000_000.0;
            long memDeltaKb = (usedMemoryBytes() - memBefore) / 1024;

            System.out.printf(
                    "BENCHMARK_SUMMARY | perm_us=%.4f | combat_cmd_us=%.4f | defensive_us=%.4f | hmac_us=%.4f | yaml_200_ms=%.2f (%.0f files/s) | mem_delta_kb=%d%n",
                    permUs, combatCmdUs, defensiveUs, hmacUs, yamlMsTotal, yamlPerSec, memDeltaKb);

            assertTrue(permUs < 50.0, "Permission hot-path budget exceeded: " + permUs + "us");
            assertTrue(combatCmdUs < 50.0, "Combat command filter budget exceeded: " + combatCmdUs + "us");
            assertTrue(defensiveUs < 50.0, "Defensive hot-path budget exceeded: " + defensiveUs + "us");
        }
    }

    private static long usedMemoryBytes() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }
}
