package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefensiveModuleTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    @Test
    void breachSwapWindowDetectsChangedWeaponWithinWindowOnly() {
        BreachSwapGuard guard = new BreachSwapGuard();
        guard.configure(80L);
        UUID player = UUID.randomUUID();

        assertFalse(guard.evaluateAttack(player, "MACE[breach=1]", 1_000L).violation());

        guard.recordSlotChange(player, "IRON_SWORD[]", "MACE[breach=1]", 1_000L);
        assertTrue(guard.evaluateAttack(player, "MACE[breach=1]", 1_050L).violation());
        assertTrue(guard.evaluateAttack(player, "MACE[breach=1]", 1_080L).violation());
        assertFalse(guard.evaluateAttack(player, "MACE[breach=1]", 1_081L).violation());

        // Same weapon swapped to another identical stack: unchanged attributes are allowed.
        guard.recordSlotChange(player, "IRON_SWORD[]", "IRON_SWORD[]", 2_000L);
        assertFalse(guard.evaluateAttack(player, "IRON_SWORD[]", 2_010L).violation());

        // Desync where current item differs from the recorded new slot is flagged.
        guard.recordSlotChange(player, "MACE[breach=1]", "MACE[breach=1]", 3_000L);
        assertTrue(guard.evaluateAttack(player, "MACE[]", 3_010L).violation());

        guard.clear(player);
        assertFalse(guard.evaluateAttack(player, "MACE[breach=1]", 3_020L).violation());
    }

    @Test
    void saltedIpHashingIsDeterministicAndNeverStoresRawIp(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("defensive-test");
        Path dataFile = tempDir.resolve("data").resolve("anti-alt.yml");
        try (YamlFileStore store = new YamlFileStore(log)) {
            AntiAltService first = new AntiAltService(dataFile, store);
            first.load();

            String hashA = first.hashIp("203.0.113.7");
            String hashA2 = first.hashIp("203.0.113.7");
            String hashB = first.hashIp("198.51.100.9");
            assertEquals(hashA, hashA2, "same IP and salt must hash deterministically");
            assertNotEquals(hashA, hashB, "different IPs must hash differently");
            assertEquals(64, hashA.length(), "HMAC-SHA256 hex digest length");
            assertNotNull(first.salt());
            assertTrue(first.salt().length() >= 32);

            first.evaluateJoin(UUID.randomUUID(), "203.0.113.7", 3, true);
            store.awaitPath(dataFile, 5, TimeUnit.SECONDS);

            AntiAltService reloaded = new AntiAltService(dataFile, store);
            reloaded.load();
            assertEquals(first.salt(), reloaded.salt(), "salt must persist across reloads");
            assertEquals(hashA, reloaded.hashIp("203.0.113.7"));

            String persisted = Files.readString(dataFile, StandardCharsets.UTF_8);
            assertFalse(persisted.contains("203.0.113.7"), "raw IP must never be persisted");
            assertTrue(persisted.contains("salt:"), "salt must be persisted for deterministic hashing");
        }
    }

    @Test
    void antiAltCapsAccountsPerHashedIpAndHonoursExemptions(@TempDir Path tempDir) {
        Logger log = Logger.getLogger("defensive-test");
        Path dataFile = tempDir.resolve("anti-alt.yml");
        try (YamlFileStore store = new YamlFileStore(log)) {
            AntiAltService service = new AntiAltService(dataFile, store);
            service.load();

            String ip = "203.0.113.7";
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            UUID c = UUID.randomUUID();
            UUID d = UUID.randomUUID();
            UUID e = UUID.randomUUID();

            AntiAltService.JoinDecision first = service.evaluateJoin(a, ip, 3, false);
            assertTrue(first.allowed());
            assertFalse(first.exceeded());
            assertTrue(service.evaluateJoin(b, ip, 3, false).allowed());
            assertTrue(service.evaluateJoin(c, ip, 3, false).allowed());

            AntiAltService.JoinDecision fourth = service.evaluateJoin(d, ip, 3, false);
            assertTrue(fourth.exceeded());
            assertTrue(fourth.blocked());
            assertFalse(fourth.allowed());
            assertEquals(3, fourth.linkedCount());

            // Existing linked account rejoining must never exceed the cap.
            assertFalse(service.evaluateJoin(a, ip, 3, false).exceeded());

            // Different IP is independent.
            assertTrue(service.evaluateJoin(e, "198.51.100.9", 3, false).allowed());

            // Alert-only mode allows the join but still flags it as exceeded.
            AntiAltService.JoinDecision alertOnly = service.evaluateJoin(d, ip, 3, true);
            assertTrue(alertOnly.allowed());
            assertTrue(alertOnly.exceeded());
            assertFalse(alertOnly.blocked());
            assertEquals(4, alertOnly.linkedCount());

            // Explicit UUID exemption bypasses the cap.
            assertTrue(service.toggleExemptUuid(d));
            assertTrue(service.isUuidExempt(d));
            AntiAltService.JoinDecision exemptJoin = service.evaluateJoin(d, ip, 3, false);
            assertTrue(exemptJoin.allowed());
            assertTrue(exemptJoin.exempt());
            assertFalse(exemptJoin.blocked());

            // Explicit IP-hash exemption applies to every account on that hash.
            String sharedIp = "192.0.2.55";
            String sharedHash = service.hashIp(sharedIp);
            service.addExemptHash(sharedHash);
            assertTrue(service.isHashExempt(sharedHash));
            UUID x = UUID.randomUUID();
            UUID y = UUID.randomUUID();
            assertTrue(service.evaluateJoin(x, sharedIp, 1, false).allowed());
            AntiAltService.JoinDecision secondExempt = service.evaluateJoin(y, sharedIp, 1, false);
            assertTrue(secondExempt.allowed());
            assertTrue(secondExempt.exempt());
            assertFalse(secondExempt.exceeded());

            assertTrue(service.removeExemptUuid(d));
            assertFalse(service.isUuidExempt(d));
        }
    }

    @Test
    void oreRateSlidingWindowAndCooldownBehaveDeterministically() {
        OreRateMonitor monitor = new OreRateMonitor();
        monitor.configure(60_000L, 3, 30_000L, Set.of("diamond_ore", "ancient_debris"));
        UUID player = UUID.randomUUID();

        assertTrue(monitor.recordMined(player, "diamond_ore", 0L).isEmpty());
        assertTrue(monitor.recordMined(player, "ancient_debris", 10_000L).isEmpty());

        Optional<OreRateMonitor.OreRateAlert> alert = monitor.recordMined(player, "diamond_ore", 20_000L);
        assertTrue(alert.isPresent());
        assertEquals(3, alert.get().countInWindow());
        assertEquals("diamond_ore", alert.get().material());

        // Inside alert cooldown: no duplicate alert.
        assertTrue(monitor.recordMined(player, "diamond_ore", 25_000L).isEmpty());
        assertTrue(monitor.recordMined(player, "diamond_ore", 35_000L).isEmpty());

        // Cooldown elapsed (35s after last alert): alerts again while still above threshold.
        Optional<OreRateMonitor.OreRateAlert> secondAlert = monitor.recordMined(player, "diamond_ore", 55_000L);
        assertTrue(secondAlert.isPresent());
        assertEquals(6, secondAlert.get().countInWindow());

        // Non-tracked materials never count.
        assertTrue(monitor.recordMined(player, "stone", 57_000L).isEmpty());

        // Sliding window expiry: old timestamps fall out of the window.
        OreRateMonitor sliding = new OreRateMonitor();
        sliding.configure(10_000L, 3, 0L, Set.of("diamond_ore"));
        UUID other = UUID.randomUUID();
        assertTrue(sliding.recordMined(other, "diamond_ore", 0L).isEmpty());
        assertTrue(sliding.recordMined(other, "diamond_ore", 9_000L).isEmpty());
        // t=0 expired at now=11_000 (cutoff 1_000): only 2 in window.
        assertTrue(sliding.recordMined(other, "diamond_ore", 11_000L).isEmpty());
        assertEquals(2, sliding.countInWindow(other, 11_500L));
        // Third fresh timestamp triggers the alert.
        assertTrue(sliding.recordMined(other, "diamond_ore", 12_000L).isPresent());

        sliding.clear(other);
        assertEquals(0, sliding.countInWindow(other, 12_000L));
    }

    @Test
    void seedCommandFilterBlocksDirectNamespacedAndExecuteWrappedCommands() {
        Set<String> blocked = Set.of("seed", "locate", "locatebiome");
        assertTrue(SeedCommandFilter.isBlocked("/seed", blocked));
        assertTrue(SeedCommandFilter.isBlocked("seed", blocked));
        assertTrue(SeedCommandFilter.isBlocked("/SEED extra", blocked));
        assertTrue(SeedCommandFilter.isBlocked("/minecraft:seed", blocked));
        assertTrue(SeedCommandFilter.isBlocked("/locate structure #minecraft:village_plains", blocked));
        assertTrue(SeedCommandFilter.isBlocked("/minecraft:locatebiome minecraft:plains", blocked));
        assertTrue(SeedCommandFilter.isBlocked("/execute at @s run seed", blocked));
        assertTrue(SeedCommandFilter.isBlocked("/execute as @a at @s run minecraft:locatebiome plains", blocked));

        assertFalse(SeedCommandFilter.isBlocked("/say seed is a word", blocked));
        assertFalse(SeedCommandFilter.isBlocked("/help", blocked));
        assertFalse(SeedCommandFilter.isBlocked("/", blocked));
        assertFalse(SeedCommandFilter.isBlocked(null, blocked));
        assertFalse(SeedCommandFilter.isBlocked("/seed", Set.of()));
    }

    @Test
    void configValidationAcceptsDefaultsAndRejectsMalformedValues() throws Exception {
        DefensiveModule module = new DefensiveModule();

        assertTrue(module.validateConfig(new YamlConfiguration()).isValid());
        assertTrue(module.validateConfig(yaml(
                "schema-version: 1\n"
                        + "enabled: true\n"
                        + "alerts:\n  cooldown-ms: 5000\n"
                        + "permissions:\n  allow-op-bypass: false\n"
                        + "anti-freecam:\n  enabled: true\n  strictness: STRICT\n  max-distance: 6.0\n"
                        + "anti-xray:\n  auditor-enabled: true\n  world-defaults-path: config/paper-world-defaults.yml\n"
                        + "  ore-rate:\n    enabled: true\n    window-seconds: 60\n    alert-threshold: 6\n"
                        + "    tracked-materials: [diamond_ore]\n"
                        + "anti-alt:\n  enabled: true\n  max-accounts-per-ip: 3\n  alert-only: true\n"
                        + "  exempt-uuids: []\n  exempt-ip-hashes: []\n"
                        + "seed-guard:\n  enabled: true\n  blocked-commands: [seed, locate, locatebiome]\n"
        )).isValid());

        assertFalse(module.validateConfig(yaml("anti-freecam:\n  strictness: BOGUS\n")).isValid());
        assertFalse(module.validateConfig(yaml("breach-guard:\n  swap-window-ms: -5\n")).isValid());
        assertFalse(module.validateConfig(yaml("breach-guard:\n  swap-window-ms: 5000\n")).isValid());
        assertFalse(module.validateConfig(yaml("breach-guard:\n  mode: EXPLODE\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-alt:\n  max-accounts-per-ip: 0\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-alt:\n  exempt-uuids: [not-a-uuid]\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-freecam:\n  enabled: maybe\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-freecam: true\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-xray:\n  world-defaults-path: ../secret.yml\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-xray:\n  world-defaults-path: /etc/passwd\n")).isValid());
        assertFalse(module.validateConfig(yaml("anti-xray:\n  ore-rate:\n    tracked-materials: []\n")).isValid());
        assertFalse(module.validateConfig(yaml("seed-guard:\n  blocked-commands: ['bad command']\n")).isValid());
        assertFalse(module.validateConfig(yaml("enabled: 'yes'\n")).isValid());
    }

    @Test
    void settingsParsingUsesDefaultsAndClampsOutOfRangeValues() throws Exception {
        DefensiveSettings defaults = DefensiveSettings.defaults();
        assertTrue(defaults.antiFreecam().enabled());
        assertEquals(DefensiveSettings.Strictness.NORMAL, defaults.antiFreecam().strictness());
        assertEquals(6.5d, defaults.antiFreecam().maxDistance(), 0.0001d);
        assertEquals(80L, defaults.breachGuard().swapWindowMs());
        assertEquals(DefensiveSettings.BreachMode.CANCEL, defaults.breachGuard().mode());
        assertEquals(3, defaults.antiAlt().maxAccountsPerIp());
        assertTrue(defaults.antiAlt().alertOnly());
        assertFalse(defaults.allowOpBypass());
        assertEquals(DefensiveSettings.DEFAULT_WORLD_DEFAULTS_PATH, defaults.antiXray().worldDefaultsPath());
        assertEquals(30_000L, defaults.antiXray().oreAlertCooldownMs());
        assertTrue(defaults.antiXray().trackedMaterials().contains("diamond_ore"));

        DefensiveSettings clamped = DefensiveSettings.from(yaml(
                "breach-guard:\n  swap-window-ms: 99999\n  mode: unknown\n"
                        + "anti-alt:\n  max-accounts-per-ip: 999\n"
                        + "anti-freecam:\n  strictness: weird\n  max-distance: 999\n"
                        + "anti-xray:\n  world-defaults-path: ../../escape.yml\n"
        ));
        assertEquals(1000L, clamped.breachGuard().swapWindowMs());
        assertEquals(DefensiveSettings.BreachMode.CANCEL, clamped.breachGuard().mode());
        assertEquals(50, clamped.antiAlt().maxAccountsPerIp());
        assertEquals(DefensiveSettings.Strictness.NORMAL, clamped.antiFreecam().strictness());
        assertEquals(12.0d, clamped.antiFreecam().maxDistance(), 0.0001d);
        assertEquals(DefensiveSettings.DEFAULT_WORLD_DEFAULTS_PATH, clamped.antiXray().worldDefaultsPath());
    }

    @Test
    void paperAntiXrayAuditorIsReadOnlyAndReportsRecommendations(@TempDir Path tempDir) throws Exception {
        String configText = "anti-xray:\n"
                + "  enabled: true\n"
                + "  engine-mode: 1\n"
                + "  hidden-blocks:\n    - diamond_ore\n"
                + "  replacement-blocks:\n    - stone\n";
        Path configFile = tempDir.resolve("config").resolve("paper-world-defaults.yml");
        Files.createDirectories(configFile.getParent());
        Files.writeString(configFile, configText, StandardCharsets.UTF_8);

        PaperAntiXrayAuditor auditor = new PaperAntiXrayAuditor();
        PaperAntiXrayAuditor.Report report = auditor.audit(tempDir);
        assertTrue(report.filePresent());
        assertTrue(report.readable());
        assertTrue(report.antiXrayEnabled());
        assertEquals(1, report.engineMode());
        assertEquals(1, report.hiddenBlockCount());
        assertEquals(1, report.replacementBlockCount());
        assertTrue(report.recommendations().stream().anyMatch(r -> r.contains("engine-mode 2")));
        assertEquals(configText, Files.readString(configFile, StandardCharsets.UTF_8),
                "auditor must never modify Paper config files");

        PaperAntiXrayAuditor.Report missing = auditor.audit(tempDir.resolve("other-root"));
        assertFalse(missing.filePresent());
        assertFalse(missing.recommendations().isEmpty());

        // Path traversal attempt must be refused read-only.
        PaperAntiXrayAuditor.Report escaped = auditor.audit(tempDir, "../outside.yml");
        assertFalse(escaped.readable());
    }

    @Test
    void antiDrainAndTripwireRateLimiterHonourWindowsAndCleanup() {
        AntiDrainTracker drain = new AntiDrainTracker();
        drain.configure(30_000L, 64);
        UUID placer = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        drain.recordPlacement(placer, "world", 10, 64, 20, 1_000L);
        assertTrue(drain.isProtectedFrom(other, "world", 10, 64, 20, 5_000L));
        assertFalse(drain.isProtectedFrom(placer, "world", 10, 64, 20, 5_000L));
        assertFalse(drain.isProtectedFrom(other, "world", 10, 64, 20, 32_000L));
        assertEquals(0, drain.trackedCount());

        drain.recordPlacement(placer, "world", 10, 64, 20, 1_000L);
        drain.removePlacedBy(placer);
        assertFalse(drain.isProtectedFrom(other, "world", 10, 64, 20, 2_000L));

        WindowRateLimiter limiter = new WindowRateLimiter();
        limiter.configure(1_000L, 2);
        UUID miner = UUID.randomUUID();
        assertTrue(limiter.tryAcquire(miner, 100L));
        assertTrue(limiter.tryAcquire(miner, 200L));
        assertFalse(limiter.tryAcquire(miner, 300L));
        assertTrue(limiter.tryAcquire(miner, 1_250L));
        limiter.clear(miner);
        assertTrue(limiter.tryAcquire(miner, 1_300L));
    }
}
