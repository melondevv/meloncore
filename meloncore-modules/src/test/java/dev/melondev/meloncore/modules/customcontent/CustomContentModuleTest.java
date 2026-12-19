package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.api.service.CustomContentService;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CustomContentModuleTest {

    private static final Logger LOG = Logger.getLogger("CustomContentModuleTest");

    // -------------------------------------------------------------------------
    // Config validation
    // -------------------------------------------------------------------------

    @Test
    void moduleIdentityMatchesContract() {
        CustomContentModule module = new CustomContentModule();
        assertEquals("custom-content", module.id());
        assertEquals("Custom Content", module.displayName());
        assertTrue(module instanceof CustomContentService);

        CustomContentService service = module;
        assertTrue(service.customItemIds().isEmpty());
        assertTrue(service.altarIds().isEmpty());
        assertEquals(Optional.empty(), service.createCustomItem("missing", 1));
        assertFalse(service.isOneCraftClaimed("anything"));
        assertEquals(Optional.empty(), service.identifyCustomItem(null));
    }

    @Test
    void validBoundaryConfigIsAccepted() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("enabled", true);
        cfg.set("custom-items.max-amount", 64);
        cfg.set("recipes.classic.easy-golden-apple.enabled", true);
        cfg.set("recipes.classic.enchanted-golden-apple.enabled", false);
        cfg.set("recipes.classic.cobweb.enabled", true);
        cfg.set("one-craft.broadcast", true);
        cfg.set("one-craft.title", "<gold>Claimed</gold>");
        cfg.set("one-craft.subtitle", "<gray><item></gray>");
        cfg.set("one-craft.sound", "ui.toast.challenge_complete");
        cfg.set("altars.require-specific-permission", true);
        cfg.set("altars.default-duration-seconds", 3600);
        cfg.set("altars.particle-interval-ticks", 100);
        cfg.set("altars.broadcast", false);
        cfg.set("golden-heads.drop-chance", 1.0D);
        cfg.set("golden-heads.cooldown-seconds", 86400);
        cfg.set("golden-heads.effects.regeneration.duration-seconds", 3600);
        cfg.set("golden-heads.effects.regeneration.amplifier", 10);
        cfg.set("golden-heads.effects.absorption.duration-seconds", 0);
        cfg.set("golden-heads.effects.absorption.amplifier", 0);
        cfg.set("golden-heads.effects.speed.duration-seconds", 120);
        cfg.set("golden-heads.effects.speed.amplifier", 0);

        ValidationResult result = CustomContentSettings.validate(cfg);
        assertTrue(result.isValid(), () -> "Unexpected errors: " + result.errors());
        assertTrue(result.errors().isEmpty());

        CustomContentSettings settings = CustomContentSettings.fromConfig(cfg);
        assertEquals(64, settings.maxCustomItemAmount());
        assertTrue(settings.classicEasyGoldenApple());
        assertFalse(settings.classicEnchantedGoldenApple());
        assertTrue(settings.classicCobweb());
        assertTrue(settings.requireSpecificRitualPermission());
        assertEquals(3600, settings.defaultRitualDurationSeconds());
        assertEquals(100, settings.ritualParticleIntervalTicks());
        assertEquals(1.0D, settings.goldenHeadDropChance(), 0.0001D);
        assertEquals(86400, settings.goldenHeadCooldownSeconds());
        assertEquals(10, settings.goldenHeadRegenAmplifier());
    }

    @Test
    void defaultConfigIsValidAndModuleDelegatesValidation() {
        YamlConfiguration defaults = new YamlConfiguration();
        assertTrue(CustomContentSettings.validate(defaults).isValid());
        CustomContentModule module = new CustomContentModule();
        assertTrue(module.validateConfig(defaults).isValid());

        CustomContentSettings settings = CustomContentSettings.fromConfig(defaults);
        assertEquals(64, settings.maxCustomItemAmount());
        assertFalse(settings.classicEasyGoldenApple());
        assertFalse(settings.classicEnchantedGoldenApple());
        assertFalse(settings.classicCobweb());
        assertEquals(0.25D, settings.goldenHeadDropChance(), 0.0001D);
        assertEquals(300, settings.goldenHeadCooldownSeconds());
    }

    @Test
    void malformedValuesAreRejectedInsteadOfSilentlyClamped() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("custom-items.max-amount", 0);
        cfg.set("recipes.classic.cobweb.enabled", "yes");
        cfg.set("one-craft.title", "   ");
        cfg.set("altars.default-duration-seconds", 0);
        cfg.set("altars.particle-interval-ticks", 500);
        cfg.set("golden-heads.drop-chance", 1.5D);
        cfg.set("golden-heads.cooldown-seconds", -10);
        cfg.set("golden-heads.effects.regeneration.duration-seconds", "long");
        cfg.set("golden-heads.effects.absorption.amplifier", 99);
        cfg.set("golden-heads.effects.speed.amplifier", -1);
        cfg.set("enabled", "true");

        ValidationResult result = CustomContentSettings.validate(cfg);
        assertFalse(result.isValid());
        String joined = String.join("\n", result.errors());
        assertTrue(joined.contains("'enabled'"));
        assertTrue(joined.contains("custom-items.max-amount"));
        assertTrue(joined.contains("recipes.classic.cobweb.enabled"));
        assertTrue(joined.contains("one-craft.title"));
        assertTrue(joined.contains("altars.default-duration-seconds"));
        assertTrue(joined.contains("altars.particle-interval-ticks"));
        assertTrue(joined.contains("golden-heads.drop-chance"));
        assertTrue(joined.contains("golden-heads.cooldown-seconds"));
        assertTrue(joined.contains("golden-heads.effects.regeneration.duration-seconds"));
        assertTrue(joined.contains("golden-heads.effects.absorption.amplifier"));
        assertTrue(joined.contains("golden-heads.effects.speed.amplifier"));
        assertTrue(result.errors().size() >= 11, "All invalid keys must be reported: " + result.errors());
    }

    @Test
    void wrongSectionTypesAndFractionalIntegersAreRejected() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("golden-heads", "disabled");
        cfg.set("custom-items.max-amount", 12.5D);
        ValidationResult result = CustomContentSettings.validate(cfg);
        assertFalse(result.isValid());
        String joined = String.join("\n", result.errors());
        assertTrue(joined.contains("golden-heads"));
        assertTrue(joined.contains("custom-items.max-amount"));
    }

    @Test
    void classicRecipeTogglesProduceOnlyEnabledRecipes() {
        CustomContentSettings none = CustomContentSettings.fromConfig(new YamlConfiguration());
        assertTrue(CustomRecipeRegistry.classicDefinitions(none).isEmpty());

        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("recipes.classic.easy-golden-apple.enabled", true);
        cfg.set("recipes.classic.cobweb.enabled", true);
        CustomContentSettings some = CustomContentSettings.fromConfig(cfg);
        List<CustomRecipeDefinition> recipes = CustomRecipeRegistry.classicDefinitions(some);
        assertEquals(2, recipes.size());
        assertEquals(Set.of("easy-golden-apple", "cobweb"), Set.copyOf(recipes.stream().map(CustomRecipeDefinition::id).toList()));
        assertTrue(recipes.stream().allMatch(CustomRecipeDefinition::builtin));
        assertTrue(recipes.stream().noneMatch(CustomRecipeDefinition::isOneCraft));
        assertEquals(CustomRecipeRegistry.keyFor("easy-golden-apple").toString(), "meloncore:recipe_easy-golden-apple");
    }

    // -------------------------------------------------------------------------
    // One-craft persistence
    // -------------------------------------------------------------------------

    @Test
    void oneCraftClaimPersistsAtomicallyAcrossReload(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("data/one-craft.yml");
        UUID playerId = UUID.randomUUID();
        try (YamlFileStore store = new YamlFileStore(LOG)) {
            OneCraftStore first = new OneCraftStore(store, file);
            first.load();
            assertFalse(first.isClaimed("unique-blade"));
            assertTrue(first.claim("unique-blade", playerId, "Jass"));
            assertFalse(first.claim("unique-blade", UUID.randomUUID(), "Other"));
            assertTrue(first.claim("second-item", playerId, "Jass"));

            // Save future was enqueued inside claim(); flush proves it hits disk without another call.
            assertTrue(store.flushAll(5, TimeUnit.SECONDS));
            assertTrue(Files.exists(file));
            String raw = Files.readString(file);
            assertTrue(raw.contains("unique-blade"));
            assertTrue(raw.contains("Jass"));

            OneCraftStore reloaded = new OneCraftStore(store, file);
            reloaded.load();
            assertTrue(reloaded.isClaimed("unique-blade"));
            assertTrue(reloaded.isClaimed("second-item"));
            assertEquals(playerId, reloaded.claimRecord("unique-blade").playerId());
            assertEquals("Jass", reloaded.claimRecord("unique-blade").playerName());
            assertNotNull(reloaded.claimRecord("unique-blade").claimedAt());
            assertFalse(reloaded.claimRecord("unique-blade").claimedAt().isBlank());
            assertEquals(Set.of("unique-blade", "second-item"), reloaded.claimedIds());

            assertTrue(reloaded.reset("unique-blade"));
            assertFalse(reloaded.reset("unique-blade"));
            assertTrue(store.flushAll(5, TimeUnit.SECONDS));

            OneCraftStore afterReset = new OneCraftStore(store, file);
            afterReset.load();
            assertFalse(afterReset.isClaimed("unique-blade"));
            assertTrue(afterReset.isClaimed("second-item"));

            assertEquals(1, afterReset.resetAll());
            assertTrue(store.flushAll(5, TimeUnit.SECONDS));
            OneCraftStore afterResetAll = new OneCraftStore(store, file);
            afterResetAll.load();
            assertTrue(afterResetAll.claimedIds().isEmpty());
        }
    }

    @Test
    void oneCraftClaimsAreCaseInsensitiveAndNilActorAllowed(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("one-craft.yml");
        try (YamlFileStore store = new YamlFileStore(LOG)) {
            OneCraftStore claims = new OneCraftStore(store, file);
            claims.load();
            assertTrue(claims.claim("Crafter-Item", null, "Crafter"));
            assertTrue(claims.isClaimed("crafter-item"));
            assertFalse(claims.claim("CRAFTER-ITEM", UUID.randomUUID(), "Someone"));
            assertTrue(store.flushAll(5, TimeUnit.SECONDS));
        }
    }

    // -------------------------------------------------------------------------
    // Ingredient verification math
    // -------------------------------------------------------------------------

    @Test
    void ingredientMathAggregatesDuplicatesAndReportsExactShortages() {
        List<AltarIngredient> ingredients = List.of(
                new AltarIngredient(Material.GOLD_INGOT, 4),
                new AltarIngredient(Material.DIAMOND, 2),
                new AltarIngredient(Material.GOLD_INGOT, 3)
        );
        Map<Material, Integer> required = IngredientVerifier.aggregate(ingredients);
        assertEquals(7, required.get(Material.GOLD_INGOT));
        assertEquals(2, required.get(Material.DIAMOND));
        assertThrows(UnsupportedOperationException.class, () -> required.put(Material.IRON_INGOT, 1));

        Map<Material, Integer> enough = Map.of(
                Material.GOLD_INGOT, 7,
                Material.DIAMOND, 5,
                Material.IRON_INGOT, 64
        );
        assertTrue(IngredientVerifier.canFulfill(enough, required));
        assertTrue(IngredientVerifier.missing(enough, required).isEmpty());

        Map<Material, Integer> shortInventory = Map.of(
                Material.GOLD_INGOT, 5,
                Material.DIAMOND, 1
        );
        assertFalse(IngredientVerifier.canFulfill(shortInventory, required));
        Map<Material, Integer> missing = IngredientVerifier.missing(shortInventory, required);
        assertEquals(Material.GOLD_INGOT, missing.keySet().iterator().next());
        assertEquals(2, missing.get(Material.GOLD_INGOT));
        assertEquals(1, missing.get(Material.DIAMOND));
        assertEquals(2, missing.size());

        Map<Material, Integer> emptyInventory = Map.of();
        assertEquals(7, IngredientVerifier.missing(emptyInventory, required).get(Material.GOLD_INGOT));
        assertEquals(2, IngredientVerifier.missing(null, required).get(Material.DIAMOND));

        assertThrows(IllegalArgumentException.class, () -> new AltarIngredient(Material.GOLD_INGOT, 0));
        assertThrows(IllegalArgumentException.class, () -> new AltarIngredient(Material.AIR, 1));
        assertTrue(IngredientVerifier.aggregate(List.of()).isEmpty());
    }

    @Test
    void altarIngredientParsingSupportsMapsAndLists() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("altars.test.ingredients.GOLD_INGOT", 4);
        yaml.set("altars.test.ingredients.DIAMOND", 2);
        List<AltarIngredient> fromMap = AltarRegistry.parseIngredients(
                yaml.getConfigurationSection("altars.test.ingredients"));
        Map<Material, Integer> aggregated = IngredientVerifier.aggregate(fromMap);
        assertEquals(4, aggregated.get(Material.GOLD_INGOT));
        assertEquals(2, aggregated.get(Material.DIAMOND));

        List<AltarIngredient> fromList = AltarRegistry.parseIngredients(List.of(
                "REDSTONE",
                Map.of("material", "GLOWSTONE_DUST", "amount", 3)
        ));
        Map<Material, Integer> listAggregated = IngredientVerifier.aggregate(fromList);
        assertEquals(1, listAggregated.get(Material.REDSTONE));
        assertEquals(3, listAggregated.get(Material.GLOWSTONE_DUST));
        assertThrows(IllegalArgumentException.class, () -> AltarRegistry.parseIngredients(List.of("NOT_A_MATERIAL")));
    }

    // -------------------------------------------------------------------------
    // Ritual state machine & cancellation cleanup
    // -------------------------------------------------------------------------

    @Test
    void ritualSessionTicksCompleteAndCancelIdempotently() {
        UUID playerId = UUID.randomUUID();
        Map<Material, Integer> consumed = new LinkedHashMap<>();
        consumed.put(Material.DIAMOND, 2);
        consumed.put(Material.GOLD_INGOT, 4);

        RitualSession session = new RitualSession("blood-moon", playerId, 40, 10, consumed);
        assertEquals(RitualSession.State.RUNNING, session.state());
        assertEquals(40, session.remainingTicks());
        assertEquals(0.0D, session.progress(), 0.0001D);

        assertEquals(RitualSession.State.RUNNING, session.advance());
        assertEquals(30, session.remainingTicks());
        assertEquals(0.25D, session.progress(), 0.0001D);
        assertEquals(RitualSession.State.RUNNING, session.advance());
        assertEquals(20, session.remainingTicks());
        assertEquals(RitualSession.State.RUNNING, session.advance());
        assertEquals(10, session.remainingTicks());
        assertEquals(RitualSession.State.COMPLETED, session.advance());
        assertEquals(0, session.remainingTicks());
        assertEquals(RitualSession.State.COMPLETED, session.advance());
        assertFalse(session.isRunning());
        assertFalse(session.cancel());
        assertEquals(RitualSession.State.COMPLETED, session.state());

        RitualSession cancelled = new RitualSession("altar-two", playerId, 20, 5, consumed);
        assertTrue(cancelled.cancel());
        assertFalse(cancelled.cancel());
        assertEquals(RitualSession.State.CANCELLED, cancelled.state());
        assertFalse(cancelled.isRunning());
        assertEquals(RitualSession.State.CANCELLED, cancelled.advance());
        assertEquals(2, cancelled.consumed().get(Material.DIAMOND));
        assertThrows(UnsupportedOperationException.class, () -> cancelled.consumed().put(Material.IRON_INGOT, 1));

        assertThrows(IllegalArgumentException.class,
                () -> new RitualSession("bad", playerId, 0, 10, consumed));
        assertThrows(IllegalArgumentException.class,
                () -> new RitualSession("bad", playerId, 20, 0, consumed));
    }

    @Test
    void ritualManagerCancelCleansUpTaskAndRefundsExactlyOnce() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        List<Runnable> scheduledTasks = new ArrayList<>();
        List<FakeHandle> handles = new ArrayList<>();
        when(scheduler.runRegionDelayed(any(Location.class), any(Runnable.class), anyLong())).thenAnswer(invocation -> {
            scheduledTasks.add(invocation.getArgument(1));
            FakeHandle handle = new FakeHandle();
            handles.add(handle);
            return handle;
        });

        AtomicInteger refundCount = new AtomicInteger();
        AtomicReference<Map<Material, Integer>> refunded = new AtomicReference<>();
        AtomicInteger completionCount = new AtomicInteger();
        AtomicInteger particleFrames = new AtomicInteger();
        RitualManager manager = new RitualManager(
                scheduler,
                10,
                (playerId, items, location) -> {
                    refundCount.incrementAndGet();
                    refunded.set(new LinkedHashMap<>(items));
                },
                (altar, playerId, location) -> completionCount.incrementAndGet(),
                (location, color, progress) -> particleFrames.incrementAndGet()
        );

        AltarDefinition altar = testAltar("blood-moon", 2);
        UUID playerId = UUID.randomUUID();
        Map<Material, Integer> consumed = Map.of(Material.DIAMOND, 2, Material.GOLD_INGOT, 3);
        RitualSession session = manager.start(playerId, altar, new Location(null, 10, 64, 10), consumed);
        assertNotNull(session);
        assertEquals(1, manager.activeCount());
        assertTrue(manager.isActive("blood-moon"));
        assertTrue(manager.hasActiveForPlayer(playerId));
        assertEquals(1, scheduledTasks.size());
        assertNull(manager.start(UUID.randomUUID(), altar, new Location(null, 10, 64, 10), consumed),
                "Occupied altar check must be enforced by manager too");

        FakeHandle firstHandle = handles.get(0);
        assertTrue(manager.cancel("blood-moon", "shutdown", true));
        assertTrue(firstHandle.cancelled, "Tracked region task must be cancelled");
        assertEquals(RitualSession.State.CANCELLED, session.state());
        assertEquals(1, refundCount.get());
        assertEquals(consumed, refunded.get());
        assertFalse(manager.isActive("blood-moon"));
        assertEquals(0, manager.activeCount());
        assertFalse(manager.hasActiveForPlayer(playerId));

        assertFalse(manager.cancel("blood-moon", "shutdown", true), "Cancellation must be idempotent");
        assertEquals(1, refundCount.get());

        // Stale scheduled callback must not complete or refund again after cancellation.
        scheduledTasks.get(0).run();
        assertEquals(0, completionCount.get());
        assertEquals(0, particleFrames.get());
        assertEquals(1, refundCount.get());
    }

    @Test
    void ritualManagerCompletesAfterConfiguredTicksWithoutRefunding() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        Queue<Runnable> tasks = new ArrayDeque<>();
        when(scheduler.runRegionDelayed(any(Location.class), any(Runnable.class), anyLong())).thenAnswer(invocation -> {
            tasks.add(invocation.getArgument(1));
            return new FakeHandle();
        });

        AtomicInteger completions = new AtomicInteger();
        AtomicInteger refunds = new AtomicInteger();
        AtomicInteger particles = new AtomicInteger();
        RitualManager manager = new RitualManager(
                scheduler,
                10,
                (playerId, items, location) -> refunds.incrementAndGet(),
                (altar, playerId, location) -> completions.incrementAndGet(),
                (location, color, progress) -> particles.incrementAndGet()
        );

        AltarDefinition altar = testAltar("moon-altar", 2); // 40 ticks
        UUID playerId = UUID.randomUUID();
        RitualSession session = manager.start(playerId, altar, new Location(null, 0, 64, 0),
                Map.of(Material.DIAMOND, 1));
        assertNotNull(session);

        for (int i = 1; i <= 3; i++) {
            Runnable next = tasks.poll();
            assertNotNull(next);
            next.run();
            assertEquals(0, completions.get());
            assertEquals(i, particles.get());
            assertEquals(RitualSession.State.RUNNING, session.state());
            assertNotNull(tasks.peek(), "Next tick should be scheduled while running");
        }
        Runnable finalTick = tasks.poll();
        assertNotNull(finalTick);
        finalTick.run();
        assertEquals(1, completions.get());
        assertEquals(3, particles.get());
        assertEquals(0, refunds.get());
        assertEquals(RitualSession.State.COMPLETED, session.state());
        assertFalse(manager.isActive("moon-altar"));
        assertTrue(tasks.isEmpty(), "No task should be scheduled after completion");
    }

    @Test
    void ritualManagerCancelAllRefundsEveryActiveSession() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        List<FakeHandle> handles = new ArrayList<>();
        when(scheduler.runRegionDelayed(any(Location.class), any(Runnable.class), anyLong())).thenAnswer(invocation -> {
            FakeHandle handle = new FakeHandle();
            handles.add(handle);
            return handle;
        });
        AtomicInteger refundCount = new AtomicInteger();
        RitualManager manager = new RitualManager(
                scheduler,
                5,
                (playerId, items, location) -> refundCount.incrementAndGet(),
                (altar, playerId, location) -> {},
                (location, color, progress) -> {}
        );
        AltarDefinition first = testAltar("one", 1);
        AltarDefinition second = testAltar("two", 1);
        manager.start(UUID.randomUUID(), first, new Location(null, 0, 64, 0), Map.of(Material.DIAMOND, 1));
        manager.start(UUID.randomUUID(), second, new Location(null, 5, 64, 5), Map.of(Material.GOLD_INGOT, 2));
        assertEquals(2, manager.activeCount());
        assertEquals(2, manager.cancelAll("shutdown", true));
        assertEquals(2, refundCount.get());
        assertEquals(0, manager.activeCount());
        assertTrue(handles.stream().allMatch(handle -> handle.cancelled));
        assertEquals(0, manager.cancelAll("shutdown", true));
    }

    @Test
    void ritualColorParsingSupportsHexAndNamedColors() {
        assertEquals(org.bukkit.Color.fromRGB(0x5CE65C), RitualManager.parseColor("#5CE65C"));
        assertEquals(org.bukkit.Color.fromRGB(0x123456), RitualManager.parseColor("123456"));
        assertEquals(org.bukkit.Color.RED, RitualManager.parseColor("red"));
        assertEquals(org.bukkit.Color.fromRGB(0x5CE65C), RitualManager.parseColor("not-a-color"));
        assertEquals(org.bukkit.Color.fromRGB(0x5CE65C), RitualManager.parseColor(null));
    }

    // -------------------------------------------------------------------------
    // Golden head cooldowns
    // -------------------------------------------------------------------------

    @Test
    void goldenHeadCooldownsTrackExpiryAndClearOnQuit() {
        AtomicLong now = new AtomicLong(1_000L);
        GoldenHeadCooldowns cooldowns = new GoldenHeadCooldowns(now::get);
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        assertEquals(0L, cooldowns.remainingMillis(playerA));
        assertFalse(cooldowns.isOnCooldown(playerA));

        cooldowns.mark(playerA, 5_000L);
        assertTrue(cooldowns.isOnCooldown(playerA));
        assertEquals(5_000L, cooldowns.remainingMillis(playerA));

        now.set(3_500L);
        assertEquals(2_500L, cooldowns.remainingMillis(playerA));
        assertFalse(cooldowns.isOnCooldown(playerB));

        cooldowns.mark(playerB, 1_000L);
        assertTrue(cooldowns.isOnCooldown(playerB));
        assertEquals(2, cooldowns.trackedPlayers());

        // Expiry is inclusive at now == expiresAt and removes stale entries.
        now.set(4_500L);
        assertFalse(cooldowns.isOnCooldown(playerB));
        assertEquals(0L, cooldowns.remainingMillis(playerB));
        assertEquals(1, cooldowns.trackedPlayers());

        now.set(6_000L);
        assertEquals(0L, cooldowns.remainingMillis(playerA));
        assertFalse(cooldowns.isOnCooldown(playerA));

        cooldowns.mark(playerA, 0L);
        cooldowns.mark(playerA, -100L);
        assertFalse(cooldowns.isOnCooldown(playerA));

        cooldowns.mark(playerA, 10_000L);
        cooldowns.mark(playerB, 10_000L);
        cooldowns.clear(playerA); // PlayerQuitEvent cleanup
        assertFalse(cooldowns.isOnCooldown(playerA));
        assertTrue(cooldowns.isOnCooldown(playerB));
        assertEquals(1, cooldowns.trackedPlayers());

        cooldowns.clearAll(); // onDisable cleanup
        assertEquals(0, cooldowns.trackedPlayers());
        assertFalse(cooldowns.isOnCooldown(playerB));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static AltarDefinition testAltar(String id, int durationSeconds) {
        return new AltarDefinition(
                id,
                "world",
                0.0D,
                64.0D,
                0.0D,
                Material.ENCHANTING_TABLE,
                durationSeconds,
                "#5CE65C",
                List.of(new AltarIngredient(Material.DIAMOND, 2)),
                new AltarDefinition.Reward(Material.DIAMOND, null, 1),
                false,
                ""
        );
    }

    private static final class FakeHandle implements ScheduledHandle {
        private boolean cancelled;

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }
}
