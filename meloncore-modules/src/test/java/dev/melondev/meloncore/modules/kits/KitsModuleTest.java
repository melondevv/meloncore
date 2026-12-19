package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KitsModuleTest {

    private static final String VALID_CONFIG = """
            schema-version: 1
            enabled: true
            settings:
              overflow-mode: REJECT_IF_FULL
              starter-kit-on-first-join: false
              starter-kit: starter
            defaults:
              icon: CHEST
              cooldown-seconds: 120
              permission-required: true
            limits:
              max-items-per-kit: 27
              max-kits: 25
            """;

    private static YamlConfiguration yaml(String content) {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.loadFromString(content);
        } catch (InvalidConfigurationException ex) {
            throw new AssertionError("Test YAML failed to parse", ex);
        }
        return config;
    }

    private static YamlConfiguration validConfig() {
        return yaml(VALID_CONFIG);
    }

    // ------------------------------------------------------------------
    // Module metadata
    // ------------------------------------------------------------------

    @Test
    void moduleIdentityMatchesContract() {
        KitsModule module = new KitsModule();
        assertEquals("kits", module.id());
        assertEquals("Kits", module.displayName());
        assertFalse(module.description().isBlank());
    }

    // ------------------------------------------------------------------
    // Config validation
    // ------------------------------------------------------------------

    @Test
    void validConfigPassesValidation() {
        KitsModule module = new KitsModule();
        ValidationResult result = module.validateConfig(validConfig());
        assertTrue(result.isValid(), () -> "Expected valid config, errors: " + result.errors());
        assertTrue(result.errors().isEmpty());
    }

    @Test
    void defaultsParseAndClampSafely() {
        KitSettings defaults = KitSettings.parse(new YamlConfiguration());
        assertEquals(OverflowMode.DROP_AT_FEET, defaults.overflowMode());
        assertTrue(defaults.starterKitOnFirstJoin());
        assertEquals("starter", defaults.starterKitId());
        assertEquals("CHEST", defaults.defaultIcon());
        assertEquals(3600L, defaults.defaultCooldownSeconds());
        assertTrue(defaults.defaultPermissionRequired());
        assertEquals(45, defaults.maxItemsPerKit());
        assertEquals(100, defaults.maxKits());

        KitSettings clamped = KitSettings.parse(yaml("""
                settings:
                  overflow-mode: reject-if-full
                  starter-kit: 'My Starter Kit!!'
                defaults:
                  icon: 'not a material'
                  cooldown-seconds: -30
                  permission-required: false
                limits:
                  max-items-per-kit: 999
                  max-kits: 0
                """));
        assertEquals(OverflowMode.REJECT_IF_FULL, clamped.overflowMode());
        assertEquals("my-starter-kit", clamped.starterKitId());
        assertEquals("CHEST", clamped.defaultIcon());
        assertEquals(0L, clamped.defaultCooldownSeconds());
        assertFalse(clamped.defaultPermissionRequired());
        assertEquals(45, clamped.maxItemsPerKit());
        assertEquals(1, clamped.maxKits());
    }

    @Test
    void malformedValuesAreRejected() {
        KitsModule module = new KitsModule();

        checkError(module, withSetting("settings.overflow-mode", "TELEPORT"), "overflow-mode");
        checkError(module, withSetting("defaults.cooldown-seconds", -1), "cooldown-seconds");
        checkError(module, withSetting("defaults.cooldown-seconds", 31_536_001L), "cooldown-seconds");
        checkError(module, withSetting("defaults.cooldown-seconds", "soon"), "cooldown-seconds");
        checkError(module, withSetting("limits.max-items-per-kit", 46), "max-items-per-kit");
        checkError(module, withSetting("limits.max-items-per-kit", 0), "max-items-per-kit");
        checkError(module, withSetting("limits.max-kits", 0), "max-kits");
        checkError(module, withSetting("limits.max-kits", 1001), "max-kits");
        checkError(module, withSetting("defaults.icon", "iron sword!"), "defaults.icon");
        checkError(module, withSetting("settings.starter-kit-on-first-join", "maybe"), "starter-kit-on-first-join");
        checkError(module, withSetting("defaults.permission-required", "maybe"), "permission-required");
        checkError(module, withSetting("settings.starter-kit", "!!!"), "starter-kit");
        checkError(module, withSetting("enabled", "notabool"), "enabled");
        checkError(module, withSetting("schema-version", 0), "schema-version");

        YamlConfiguration scalarSection = validConfig();
        scalarSection.set("settings", "oops");
        ValidationResult result = module.validateConfig(scalarSection);
        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("settings")));
    }

    private static YamlConfiguration withSetting(String path, Object value) {
        YamlConfiguration config = validConfig();
        config.set(path, value);
        return config;
    }

    private static void checkError(KitsModule module, YamlConfiguration candidate, String expectedFragment) {
        ValidationResult result = module.validateConfig(candidate);
        assertFalse(result.isValid(), "Expected invalid config for fragment: " + expectedFragment);
        assertTrue(result.errors().stream().anyMatch(e -> e.contains(expectedFragment)),
                () -> "Expected error containing '" + expectedFragment + "' but got " + result.errors());
    }

    // ------------------------------------------------------------------
    // Kit ID sanitization
    // ------------------------------------------------------------------

    @Test
    void kitIdSanitizationHandlesHostileAndMessyInput() {
        assertTrue(KitId.normalize(null).isEmpty());
        assertTrue(KitId.normalize("").isEmpty());
        assertTrue(KitId.normalize("   ").isEmpty());
        assertTrue(KitId.normalize("!!!@@@").isEmpty());

        assertEquals("my-cool-kit", KitId.normalize("  My Cool Kit!! ").orElseThrow());
        assertEquals("pvp-basic", KitId.normalize("PVP_BASIC").orElseThrow());
        assertEquals("a-b", KitId.normalize("---a---b---").orElseThrow());
        assertEquals("evil", KitId.normalize("../../evil").orElseThrow());
        assertEquals("upper-123", KitId.normalize("UPPER 123").orElseThrow());
        assertEquals("kit", KitId.normalize("kit").orElseThrow());

        String tooLong = "a".repeat(60);
        String normalizedLong = KitId.normalize(tooLong).orElseThrow();
        assertEquals(KitId.MAX_LENGTH, normalizedLong.length());
        assertEquals("a".repeat(KitId.MAX_LENGTH), normalizedLong);

        String longWithTailDash = "a".repeat(31) + "-tail";
        String normalizedTail = KitId.normalize(longWithTailDash).orElseThrow();
        assertEquals("a".repeat(31), normalizedTail);

        assertTrue(KitId.isValid("pvp-basic"));
        assertTrue(KitId.isValid("starter"));
        assertFalse(KitId.isValid("PvP-Basic"));
        assertFalse(KitId.isValid("bad id"));
        assertFalse(KitId.isValid("-bad"));
        assertFalse(KitId.isValid("bad-"));
        assertFalse(KitId.isValid(null));
    }

    // ------------------------------------------------------------------
    // Kit definition immutability
    // ------------------------------------------------------------------

    @Test
    void kitDefinitionClampsAndDefensivelyClonesItems() {
        // ItemStack construction needs a live Paper registry, so use lightweight mocks
        // that still verify the template clones every incoming stack.
        ItemStack source = mock(ItemStack.class);
        ItemStack templateCopy = mock(ItemStack.class);
        ItemStack returnedCopy = mock(ItemStack.class);
        Material stone = mock(Material.class);
        when(stone.isAir()).thenReturn(false);
        when(source.getType()).thenReturn(stone);
        when(templateCopy.getType()).thenReturn(stone);
        when(source.clone()).thenReturn(templateCopy);
        when(templateCopy.clone()).thenReturn(returnedCopy);

        List<ItemStack> items = new ArrayList<>();
        items.add(source);

        KitDefinition definition = new KitDefinition(
                " Starter-Kit!! ", "", "grass_block", -15L, false, items);

        assertEquals("starter-kit", definition.id());
        assertEquals("Starter Kit", definition.displayName());
        assertEquals("GRASS_BLOCK", definition.iconMaterial());
        assertEquals(0L, definition.cooldownSeconds());
        assertEquals("meloncore.kit.starter-kit", definition.permissionNode());
        assertEquals(1, definition.itemCount());
        verify(source, times(1)).clone();

        List<ItemStack> fetched = definition.items();
        assertEquals(1, fetched.size());
        verify(templateCopy, times(1)).clone();

        KitDefinition emptied = definition.withItems(List.of());
        assertEquals(0, emptied.itemCount());
        assertEquals(1, definition.itemCount());
        assertEquals("Starter Kit", KitDefinition.defaultDisplayName("starter-kit"));
    }

    // ------------------------------------------------------------------
    // Safe overflow calculation
    // ------------------------------------------------------------------

    @Test
    void overflowCalculatorMergesIntoExistingStacksBeforeUsingEmptySlots() {
        List<KitOverflowCalculator.Slot> slots = List.of(
                new KitOverflowCalculator.Slot("stone", 60, 64),
                new KitOverflowCalculator.Slot(null, 0, 64),
                new KitOverflowCalculator.Slot(null, 0, 64)
        );
        KitOverflowCalculator.Result result = KitOverflowCalculator.plan(slots, 3, List.of(
                new KitOverflowCalculator.Stack("stone", 10, 64),
                new KitOverflowCalculator.Stack("dirt", 64, 64)
        ));
        assertTrue(result.fitsAll());
        assertTrue(result.leftovers().isEmpty());
    }

    @Test
    void overflowCalculatorReportsLeftoversWhenFull() {
        List<KitOverflowCalculator.Slot> slots = List.of(
                new KitOverflowCalculator.Slot("stone", 64, 64),
                new KitOverflowCalculator.Slot("stone", 64, 64)
        );
        KitOverflowCalculator.Result result = KitOverflowCalculator.plan(slots, 2, List.of(
                new KitOverflowCalculator.Stack("stone", 1, 64)
        ));
        assertFalse(result.fitsAll());
        assertEquals(List.of(new KitOverflowCalculator.Stack("stone", 1, 64)), result.leftovers());
    }

    @Test
    void overflowCalculatorHandlesPartialLeftoversAndNonStackables() {
        List<KitOverflowCalculator.Slot> slots = List.of(
                new KitOverflowCalculator.Slot("stone", 60, 64),
                new KitOverflowCalculator.Slot(null, 0, 64),
                new KitOverflowCalculator.Slot(null, 0, 64)
        );
        KitOverflowCalculator.Result result = KitOverflowCalculator.plan(slots, 3, List.of(
                new KitOverflowCalculator.Stack("stone", 10, 64),
                new KitOverflowCalculator.Stack("sword", 1, 1),
                new KitOverflowCalculator.Stack("sword", 1, 1)
        ));
        assertFalse(result.fitsAll());
        assertEquals(List.of(new KitOverflowCalculator.Stack("sword", 1, 1)), result.leftovers());

        KitOverflowCalculator.Result noSlots = KitOverflowCalculator.plan(List.of(), 0, List.of(
                new KitOverflowCalculator.Stack("stone", 7, 64)
        ));
        assertFalse(noSlots.fitsAll());
        assertEquals(List.of(new KitOverflowCalculator.Stack("stone", 7, 64)), noSlots.leftovers());

        KitOverflowCalculator.Result empty = KitOverflowCalculator.plan(List.of(), 0, List.of());
        assertTrue(empty.fitsAll());
        assertTrue(empty.leftovers().isEmpty());
    }

    // ------------------------------------------------------------------
    // Persistent cooldown math, reset, and starter flag
    // ------------------------------------------------------------------

    @Test
    void cooldownMathHandlesExpiryBoundariesAndSaturation() {
        assertEquals(Duration.ofMillis(500), KitCooldownStore.remainingFrom(1_500L, 1_000L));
        assertEquals(Duration.ZERO, KitCooldownStore.remainingFrom(1_500L, 1_500L));
        assertEquals(Duration.ZERO, KitCooldownStore.remainingFrom(1_500L, 1_700L));
        assertEquals(Duration.ZERO, KitCooldownStore.remainingFrom(0L, 1_000L));

        assertEquals(1_500L, KitCooldownStore.expiryAt(1_000L, Duration.ofMillis(500)));
        assertEquals(0L, KitCooldownStore.expiryAt(1_000L, Duration.ZERO));
        assertEquals(0L, KitCooldownStore.expiryAt(1_000L, Duration.ofSeconds(-5)));
        assertEquals(0L, KitCooldownStore.expiryAt(1_000L, null));
        assertEquals(Long.MAX_VALUE, KitCooldownStore.expiryAt(1_000L, Duration.ofSeconds(Long.MAX_VALUE)));
    }

    @Test
    void persistentCooldownSurvivesEvictionAndReload(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("kits-test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        long baseTime = 1_700_000_000_000L;
        UUID player = UUID.randomUUID();

        try (YamlFileStore storage = new YamlFileStore(log)) {
            PlayerDataRepository repository = new PlayerDataRepository(
                    tempDir.resolve("players"), storage, migrations, 64);
            AtomicLong clock = new AtomicLong(baseTime);
            KitCooldownStore store = new KitCooldownStore(repository, clock::get);

            store.setCooldown(player, "Starter", Duration.ofSeconds(90));
            assertEquals(Duration.ofSeconds(90), store.remaining(player, "starter"));

            YamlConfiguration persisted = repository.getOrLoad(player);
            assertEquals(baseTime + 90_000L, persisted.getLong("kit-cooldowns.starter"));

            clock.addAndGet(30_000L);
            assertEquals(Duration.ofSeconds(60), store.remaining(player, "starter"));

            repository.saveAndEvict(player).get(5, TimeUnit.SECONDS);
            storage.awaitPath(repository.fileFor(player), 5, TimeUnit.SECONDS);

            PlayerDataRepository reloadedRepository = new PlayerDataRepository(
                    tempDir.resolve("players"), storage, migrations, 64);
            KitCooldownStore reloadedStore = new KitCooldownStore(reloadedRepository, clock::get);
            assertEquals(Duration.ofSeconds(60), reloadedStore.remaining(player, "starter"));
            assertEquals(60L, reloadedStore.remaining(player, "starter").toSeconds());

            clock.addAndGet(60_000L);
            assertEquals(Duration.ZERO, reloadedStore.remaining(player, "starter"));
            clock.addAndGet(5_000L);
            assertEquals(Duration.ZERO, reloadedStore.remaining(player, "starter"));
        }
    }

    @Test
    void resetClearsTargetedKitOrAllKitsAndStarterFlagPersists(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("kits-test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        UUID player = UUID.randomUUID();

        try (YamlFileStore storage = new YamlFileStore(log)) {
            PlayerDataRepository repository = new PlayerDataRepository(
                    tempDir.resolve("players"), storage, migrations, 64);
            AtomicLong clock = new AtomicLong(1_700_000_000_000L);
            KitCooldownStore store = new KitCooldownStore(repository, clock::get);
            KitsModule module = new KitsModule();
            module.bindCooldownStore(store);

            store.setCooldown(player, "starter", Duration.ofSeconds(60));
            store.setCooldown(player, "pvp-basic", Duration.ofSeconds(120));
            assertFalse(store.remaining(player, "starter").isZero());
            assertFalse(store.remaining(player, "pvp-basic").isZero());

            module.resetCooldown(player, "starter");
            assertEquals(Duration.ZERO, store.remaining(player, "starter"));
            assertFalse(store.remaining(player, "pvp-basic").isZero());

            module.resetCooldown(player, "all");
            assertEquals(Duration.ZERO, store.remaining(player, "pvp-basic"));

            store.setCooldown(player, "starter", Duration.ofSeconds(60));
            module.resetCooldown(player, "*");
            assertEquals(Duration.ZERO, store.remaining(player, "starter"));

            assertTrue(KitsModule.isResetAllToken(null));
            assertTrue(KitsModule.isResetAllToken(" "));
            assertTrue(KitsModule.isResetAllToken("*"));
            assertTrue(KitsModule.isResetAllToken("ALL"));
            assertFalse(KitsModule.isResetAllToken("starter"));

            assertFalse(store.isStarterClaimed(player));
            store.markStarterClaimed(player);
            assertTrue(store.isStarterClaimed(player));

            repository.saveAndEvict(player).get(5, TimeUnit.SECONDS);
            storage.awaitPath(repository.fileFor(player), 5, TimeUnit.SECONDS);

            PlayerDataRepository reloaded = new PlayerDataRepository(
                    tempDir.resolve("players"), storage, migrations, 64);
            KitCooldownStore reloadedStore = new KitCooldownStore(reloaded, clock::get);
            assertTrue(reloadedStore.isStarterClaimed(player));
            assertEquals(Duration.ZERO, reloadedStore.remaining(player, "starter"));
        }
    }

    @Test
    void durationFormattingIsReadable() {
        assertEquals("0s", KitsModule.formatDuration(Duration.ZERO));
        assertEquals("0s", KitsModule.formatDuration(Duration.ofMillis(-5)));
        assertEquals("1s", KitsModule.formatDuration(Duration.ofMillis(1)));
        assertEquals("1m 30s", KitsModule.formatDuration(Duration.ofSeconds(90)));
        assertEquals("1h", KitsModule.formatDuration(Duration.ofSeconds(3600)));
        assertEquals("1h 1m", KitsModule.formatDuration(Duration.ofSeconds(3660)));
        assertEquals("2d", KitsModule.formatDuration(Duration.ofHours(48)));
        assertNotNull(KitsModule.formatDuration(Duration.ofHours(25)));
    }
}
