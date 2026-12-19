package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.api.event.MelonCombatTagEvent;
import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.command.CooldownTracker;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CombatModuleTest {

    private static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone;

        private MutableClock(Instant initial, ZoneId zone) {
            this.instant = initial;
            this.zone = zone;
        }

        void advance(Duration duration) {
            this.instant = this.instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private static YamlConfiguration yaml(String text) throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    private static Player mockPlayer(UUID id) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        return player;
    }

    @Test
    void moduleIdMatchesContract() {
        CombatModule module = new CombatModule();
        assertEquals("combat", module.id());
        assertEquals("Combat", module.displayName());
        assertFalse(module.description().isBlank());
    }

    @Test
    void tagStateTransitionsFireEventAndExpireCleanly() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
        UUID playerId = UUID.randomUUID();
        Player player = mockPlayer(playerId);
        AtomicInteger publishedEvents = new AtomicInteger();
        AtomicReference<MelonCombatTagEvent> lastEvent = new AtomicReference<>();

        CombatTagService service = new CombatTagService(
                clock,
                id -> id.equals(playerId) ? player : null,
                event -> {
                    publishedEvents.incrementAndGet();
                    lastEvent.set(event);
                    return event.isCancelled();
                }
        );

        AtomicInteger taggedCallbacks = new AtomicInteger();
        AtomicInteger untaggedCallbacks = new AtomicInteger();
        service.addListener(new CombatTagService.TagListener() {
            @Override
            public void onTagged(CombatTagSnapshot snapshot) {
                taggedCallbacks.incrementAndGet();
            }

            @Override
            public void onUntagged(UUID id) {
                untaggedCallbacks.incrementAndGet();
            }
        });

        UUID opponentId = UUID.randomUUID();
        assertFalse(service.isInCombat(playerId));
        assertTrue(service.tag(player, opponentId, Duration.ofSeconds(15), "pvp"));
        assertEquals(1, publishedEvents.get());
        assertEquals(15, lastEvent.get().getDuration().toSeconds());
        assertTrue(service.isInCombat(playerId));
        assertEquals(1, taggedCallbacks.get());

        CombatTagSnapshot snapshot = service.getTag(playerId).orElseThrow();
        assertEquals(playerId, snapshot.playerId());
        assertEquals(opponentId, snapshot.opponentId());
        assertEquals("pvp", snapshot.reason());
        assertEquals(Instant.parse("2026-12-18T12:00:15Z"), snapshot.expiresAt());
        assertEquals(15, snapshot.remainingSeconds(clock.instant()));

        // Shorter follow-up tag must not shorten an active longer tag.
        clock.advance(Duration.ofSeconds(5));
        assertTrue(service.tag(player, opponentId, Duration.ofSeconds(2), "pvp"));
        assertEquals(Instant.parse("2026-12-18T12:00:15Z"), service.getTag(playerId).orElseThrow().expiresAt());
        assertTrue(service.remainingFraction(playerId, clock.instant()) > 0.6f);

        // Longer follow-up tag extends expiry.
        assertTrue(service.tag(player, opponentId, Duration.ofSeconds(30), "pvp"));
        assertEquals(Instant.parse("2026-12-18T12:00:35Z"), service.getTag(playerId).orElseThrow().expiresAt());

        assertTrue(service.untag(playerId));
        assertFalse(service.untag(playerId));
        assertFalse(service.isInCombat(playerId));
        assertEquals(1, untaggedCallbacks.get());

        // Tag again and advance past expiry: lazy expiry clears state and fires untag once.
        assertTrue(service.tag(player, opponentId, Duration.ofSeconds(10), "pvp"));
        clock.advance(Duration.ofSeconds(11));
        assertFalse(service.isInCombat(playerId));
        assertTrue(service.getTag(playerId).isEmpty());
        assertEquals(2, untaggedCallbacks.get());
        assertFalse(service.untag(playerId));
    }

    @Test
    void cancelledTagEventPreventsTagging() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
        UUID playerId = UUID.randomUUID();
        Player player = mockPlayer(playerId);
        CombatTagService service = new CombatTagService(clock, id -> player, event -> {
            event.setCancelled(true);
            return event.isCancelled();
        });
        assertFalse(service.tag(player, UUID.randomUUID(), Duration.ofSeconds(10), "pvp"));
        assertFalse(service.isInCombat(playerId));
        assertTrue(service.getTag(playerId).isEmpty());
    }

    @Test
    void tagEventDurationMutationIsHonoredAndZeroDurationsRejected() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
        UUID playerId = UUID.randomUUID();
        Player player = mockPlayer(playerId);
        CombatTagService service = new CombatTagService(clock, id -> player, event -> {
            event.setDuration(Duration.ofSeconds(42));
            return false;
        });
        assertTrue(service.tag(player, null, Duration.ofSeconds(5), "mob"));
        assertEquals(Instant.parse("2026-12-18T12:00:42Z"), service.getTag(playerId).orElseThrow().expiresAt());

        assertThrows(IllegalArgumentException.class,
                () -> service.tag(player, null, Duration.ZERO, "mob"));
        assertThrows(IllegalArgumentException.class,
                () -> service.tag(player, null, Duration.ofSeconds(-1), "mob"));
    }

    @Test
    void commandNamespaceStrippingAndBlacklistWhitelistModes() {
        assertEquals("home", CombatRestrictions.normalizeCommand("/essentials:home Steve"));
        assertEquals("tp", CombatRestrictions.normalizeCommand("  /minecraft:tp 1 2 3"));
        assertEquals("home", CombatRestrictions.normalizeCommand("/HOME"));
        assertEquals("", CombatRestrictions.normalizeCommand("   "));
        assertEquals("", CombatRestrictions.normalizeCommand(null));

        List<String> blacklist = List.of("home", "essentials:tpa", "/spawn");
        assertTrue(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.BLACKLIST, blacklist, "/essentials:home"));
        assertTrue(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.BLACKLIST, blacklist, "/tpa Steve"));
        assertTrue(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.BLACKLIST, blacklist, "/minecraft:spawn"));
        assertFalse(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.BLACKLIST, blacklist, "/msg Steve hi"));
        assertFalse(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.BLACKLIST, List.of(), "/home"));

        List<String> whitelist = List.of("home", "msg");
        assertFalse(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.WHITELIST, whitelist, "/essentials:home"));
        assertFalse(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.WHITELIST, whitelist, "/msg Steve hi"));
        assertTrue(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.WHITELIST, whitelist, "/essentials:tp Steve 1 2"));
        assertTrue(CombatRestrictions.isCommandBlocked(
                CombatConfig.CommandMode.WHITELIST, List.of(), "/home"));
    }

    @Test
    void damageCapsClampAndMultipliersApplyButNeverScaleKillOrVoid() throws Exception {
        CombatConfig config = CombatConfig.parse(yaml("""
                tweaks:
                  damage:
                    caps:
                      mace: 5.0
                      fall: 3.0
                    multipliers:
                      FALL: 2.0
                      PROJECTILE: 0.5
                """));

        assertEquals(5.0, CombatDamageRules.adjust(
                12.0, EntityDamageEvent.DamageCause.ENTITY_ATTACK, CombatConfig.DamageKind.MACE, config), 1e-9);
        assertEquals(4.0, CombatDamageRules.adjust(
                4.0, EntityDamageEvent.DamageCause.ENTITY_ATTACK, CombatConfig.DamageKind.MACE, config), 1e-9);
        // 4.0 * 2.0 = 8.0, then clamped to fall cap 3.0.
        assertEquals(3.0, CombatDamageRules.adjust(
                4.0, EntityDamageEvent.DamageCause.FALL, CombatConfig.DamageKind.FALL, config), 1e-9);
        // 10.0 * 0.5 = 5.0, no arrow cap configured.
        assertEquals(5.0, CombatDamageRules.adjust(
                10.0, EntityDamageEvent.DamageCause.PROJECTILE, CombatConfig.DamageKind.ARROW, config), 1e-9);

        // Zero/negative/invalid base damage is never inflated.
        assertEquals(0.0, CombatDamageRules.adjust(
                0.0, EntityDamageEvent.DamageCause.FALL, CombatConfig.DamageKind.FALL, config), 1e-9);
        assertEquals(-1.0, CombatDamageRules.adjust(
                -1.0, EntityDamageEvent.DamageCause.FALL, CombatConfig.DamageKind.FALL, config), 1e-9);

        // Kill/VOID/suicide are returned untouched even if a cap kind is present.
        assertEquals(100.0, CombatDamageRules.adjust(
                100.0, EntityDamageEvent.DamageCause.VOID, CombatConfig.DamageKind.MACE, config), 1e-9);
        assertEquals(100.0, CombatDamageRules.adjust(
                100.0, EntityDamageEvent.DamageCause.KILL, CombatConfig.DamageKind.MACE, config), 1e-9);
        assertEquals(100.0, CombatDamageRules.adjust(
                100.0, EntityDamageEvent.DamageCause.SUICIDE, CombatConfig.DamageKind.FALL, config), 1e-9);
        assertTrue(CombatDamageRules.isUnscalable(EntityDamageEvent.DamageCause.VOID));
        assertTrue(CombatDamageRules.isUnscalable(EntityDamageEvent.DamageCause.KILL));
    }

    @Test
    void newbieProtectionDropsImmediatelyOnAttack() throws Exception {
        CombatConfig config = CombatConfig.defaults();
        long now = 1_800_000_000_000L;
        long day = Duration.ofHours(24).toMillis();

        assertTrue(CombatProtectionPolicy.isNewbieProtected(true, now - 1_000L, now, day, false));
        assertFalse(CombatProtectionPolicy.isNewbieProtected(true, now - day, now, day, false));
        assertFalse(CombatProtectionPolicy.isNewbieProtected(false, now, now, day, false));
        assertFalse(CombatProtectionPolicy.isNewbieProtected(true, now, now, day, true));

        // Newbie attacks a non-protected player: protection drops, damage is allowed.
        CombatProtectionPolicy.AttackResolution attack = CombatProtectionPolicy.evaluateAttack(
                true, false, false, false, config);
        assertTrue(attack.dropNewbieForAttacker());
        assertFalse(attack.cancelDamage());
        // The drop is immediate: after marking dropped, the same newbie is no longer protected.
        assertFalse(CombatProtectionPolicy.isNewbieProtected(true, now, now, day, true));

        // Protected victim blocks incoming PvP damage.
        CombatProtectionPolicy.AttackResolution blocked = CombatProtectionPolicy.evaluateAttack(
                true, true, false, false, config);
        assertTrue(blocked.dropNewbieForAttacker());
        assertTrue(blocked.cancelDamage());

        // Drop-on-attack disabled keeps the attacker's protection intact.
        CombatConfig noDrop = CombatConfig.parse(yaml("""
                tweaks:
                  newbie-protection:
                    enabled: true
                    duration-seconds: 3600
                    drop-on-attack: false
                    block-incoming-pvp: true
                """));
        CombatProtectionPolicy.AttackResolution kept = CombatProtectionPolicy.evaluateAttack(
                true, false, false, false, noDrop);
        assertFalse(kept.dropNewbieForAttacker());
        assertFalse(kept.cancelDamage());
    }

    @Test
    void nakedProtectionDependsOnArmorAndDropsOnAttack() throws Exception {
        assertTrue(CombatProtectionPolicy.isNakedProtected(true, false, false));
        assertFalse(CombatProtectionPolicy.isNakedProtected(true, false, true));
        assertFalse(CombatProtectionPolicy.isNakedProtected(true, true, false));
        assertFalse(CombatProtectionPolicy.isNakedProtected(false, false, false));

        CombatConfig config = CombatConfig.defaults();
        CombatProtectionPolicy.AttackResolution resolution = CombatProtectionPolicy.evaluateAttack(
                false, false, true, true, config);
        assertTrue(resolution.dropNakedForAttacker());
        assertTrue(resolution.cancelDamage());
    }

    @Test
    void bundledDefaultCombatYmlIsValidAndParsed() throws Exception {
        Path resources = Path.of("..", "meloncore-plugin", "src", "main", "resources", "modules", "combat.yml");
        if (!Files.exists(resources)) {
            resources = Path.of("meloncore-plugin", "src", "main", "resources", "modules", "combat.yml");
        }
        assertTrue(Files.exists(resources), "Expected default combat.yml at " + resources.toAbsolutePath());
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(Files.readString(resources));

        CombatModule module = new CombatModule();
        ValidationResult result = module.validateConfig(yaml);
        assertTrue(result.isValid(), "Default combat.yml must validate: " + result.errors());

        CombatConfig parsed = CombatConfig.parse(yaml);
        assertTrue(parsed.pvpDefaultEnabled());
        assertEquals(15, parsed.tagging().duration().toSeconds());
        assertEquals(CombatConfig.WorldMode.BLACKLIST, parsed.tagging().worldMode());
        assertEquals(10, parsed.tagging().display().updateTicks());
        assertEquals(CombatConfig.CommandMode.BLACKLIST, parsed.restrictions().commandMode());
        assertTrue(parsed.restrictions().commandList().contains("home"));
        assertEquals(100, parsed.tweaks().shieldDisableCooldownTicks());
        assertEquals("minecraft:entity.player.death", parsed.tweaks().killSound().soundKey());
        assertTrue(parsed.tweaks().newbieProtection().enabled());
        assertTrue(parsed.tweaks().nakedProtection().enabled());
        assertFalse(parsed.message("logout-broadcast").isBlank());
    }

    @Test
    void validateConfigReportsMalformedValuesAndBounds() throws Exception {
        CombatModule module = new CombatModule();

        assertTrue(module.validateConfig(yaml("""
                schema-version: 1
                tagging:
                  enabled: true
                  duration-seconds: 15
                  world-mode: WHITELIST
                  worlds: [world, world_nether]
                  display:
                    boss-bar: true
                    action-bar: false
                    update-ticks: 10
                logging:
                  ban:
                    enabled: true
                    duration-seconds: 3600
                restrictions:
                  commands:
                    mode: BLACKLIST
                    list: [home, essentials:tpa]
                tweaks:
                  shield-disable-cooldown-ticks: 100
                  damage:
                    caps:
                      mace: 8.0
                      tnt-minecart: 0
                    multipliers:
                      FALL: 1.5
                  kill-sound:
                    enabled: true
                    key: "minecraft:entity.player.death"
                    volume: 1.0
                    pitch: 1.0
                """)).isValid());

        assertErrorContains(module, "tagging.duration-seconds", "0", "tagging.duration-seconds");
        assertErrorContains(module, "tagging.duration-seconds", "99999", "tagging.duration-seconds");
        assertErrorContains(module, "tagging.duration-seconds", "\"fast\"", "tagging.duration-seconds");
        assertErrorContains(module, "tagging.world-mode", "ALL", "tagging.world-mode");
        assertErrorContains(module, "tagging.display.update-ticks", "0", "tagging.display.update-ticks");
        assertErrorContains(module, "tagging.display.boss-bar", "yes-please", "tagging.display.boss-bar");
        assertErrorContains(module, "restrictions.commands.mode", "DENY", "restrictions.commands.mode");
        assertErrorContains(module, "restrictions.commands.list", "not-a-list", "restrictions.commands.list");
        assertErrorContains(module, "tweaks.shield-disable-cooldown-ticks", "-1", "shield-disable-cooldown-ticks");
        assertErrorContains(module, "tweaks.damage.caps.mace", "-2", "tweaks.damage.caps.mace");
        assertErrorContains(module, "tweaks.damage.caps.unknown", "3", "Unknown damage cap");
        assertErrorContains(module, "tweaks.damage.multipliers.VOID", "2.0", "may not scale VOID");
        assertErrorContains(module, "tweaks.damage.multipliers.KILL", "2.0", "may not scale KILL");
        assertErrorContains(module, "tweaks.damage.multipliers.FALL", "99.0", "multipliers.FALL");
        assertErrorContains(module, "tweaks.damage.multipliers.BOGUS", "1.0", "Unknown damage cause");
        assertErrorContains(module, "tweaks.kill-sound.key", "\"nope!!\"", "tweaks.kill-sound.key");
        assertErrorContains(module, "tweaks.kill-sound.volume", "100", "tweaks.kill-sound.volume");
        assertErrorContains(module, "tweaks.kill-sound.pitch", "0.1", "tweaks.kill-sound.pitch");
        assertErrorContains(module, "logging.ban.duration-seconds", "0", "logging.ban.duration-seconds");
        assertErrorContains(module, "tweaks.newbie-protection.duration-seconds", "0",
                "tweaks.newbie-protection.duration-seconds");
    }

    @Test
    void parseFallsBackToSafeDefaultsForMalformedValues() throws Exception {
        CombatConfig parsed = CombatConfig.parse(yaml("""
                tagging:
                  duration-seconds: -5
                  world-mode: BROKEN
                  display:
                    update-ticks: 0
                restrictions:
                  commands:
                    mode: BROKEN
                    list: []
                tweaks:
                  shield-disable-cooldown-ticks: -10
                  damage:
                    multipliers:
                      VOID: 5.0
                      FALL: 99.0
                      PROJECTILE: 0.5
                logging:
                  ban:
                    duration-seconds: 0
                """));
        assertEquals(15, parsed.tagging().duration().toSeconds());
        assertEquals(CombatConfig.WorldMode.BLACKLIST, parsed.tagging().worldMode());
        assertEquals(10, parsed.tagging().display().updateTicks());
        assertEquals(CombatConfig.CommandMode.BLACKLIST, parsed.restrictions().commandMode());
        assertTrue(parsed.restrictions().commandList().isEmpty());
        assertEquals(100, parsed.tweaks().shieldDisableCooldownTicks());
        assertEquals(1.0, parsed.tweaks().damage().multiplier("VOID"), 1e-9);
        assertEquals(1.0, parsed.tweaks().damage().multiplier("FALL"), 1e-9);
        assertEquals(0.5, parsed.tweaks().damage().multiplier("PROJECTILE"), 1e-9);
        assertEquals(3600, parsed.logging().ban().duration().toSeconds());
    }

    @Test
    void pvpToggleServiceViewReflectsModuleState() throws Exception {
        CombatConfig parsed = CombatConfig.parse(yaml("""
                pvp:
                  default-enabled: false
                """));
        assertFalse(parsed.pvpDefaultEnabled());
        // The service contract should reflect direct state changes made by commands/API.
        CombatModule module = new CombatModule();
        CombatServiceImplHarness harness = CombatServiceImplHarness.create(module);
        assertTrue(harness.service().isPvpEnabled());
        harness.service().setPvpEnabled(false);
        assertFalse(harness.service().isPvpEnabled());
        assertFalse(harness.service().isInCombat(UUID.randomUUID()));
        assertTrue(harness.service().getTag(UUID.randomUUID()).isEmpty());
        assertFalse(harness.service().isGraceActive());
        assertEquals(0L, harness.service().graceRemainingSeconds());
    }

    /** Minimal reflective harness to exercise the private CombatService implementation without a server. */
    private static final class CombatServiceImplHarness {
        private final dev.melondev.meloncore.api.service.CombatService service;

        private CombatServiceImplHarness(dev.melondev.meloncore.api.service.CombatService service) {
            this.service = service;
        }

        static CombatServiceImplHarness create(CombatModule module) throws Exception {
            Class<?> implClass = Class.forName("dev.melondev.meloncore.modules.combat.CombatModule$CombatServiceImpl");
            var constructor = implClass.getDeclaredConstructor(CombatModule.class);
            constructor.setAccessible(true);
            Object impl = constructor.newInstance(module);
            return new CombatServiceImplHarness((dev.melondev.meloncore.api.service.CombatService) impl);
        }

        dev.melondev.meloncore.api.service.CombatService service() {
            return service;
        }
    }

    private void assertErrorContains(
            CombatModule module,
            String dottedPath,
            String rawValue,
            String expectedFragment
    ) throws Exception {
        String yamlText = nestedYaml(dottedPath, rawValue);
        ValidationResult result = module.validateConfig(yaml(yamlText));
        assertFalse(result.isValid(), "Expected validation to fail for: " + yamlText);
        assertTrue(result.errors().stream().anyMatch(error -> error.contains(expectedFragment)),
                "Expected error containing '" + expectedFragment + "' but got " + result.errors());
    }

    private static String nestedYaml(String dottedPath, String rawValue) {
        String[] parts = dottedPath.split("\\.");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            builder.append("  ".repeat(i)).append(parts[i]).append(":\n");
        }
        builder.append("  ".repeat(parts.length - 1)).append(parts[parts.length - 1])
                .append(": ").append(rawValue).append('\n');
        return builder.toString();
    }

    @Test
    void enableRegistersCombatServiceAndDisableCleansItUp(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("combat-test");
        try (YamlFileStore store = new YamlFileStore(log);
             AuditLogService audit = new AuditLogService(tempDir.resolve("logs"), log)) {
            BackupManager backups = new BackupManager(tempDir, log, 5);
            MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
            ConfigManager configManager = new ConfigManager(tempDir, store, migrations, n -> null, log);
            configManager.loadInitial(Set.of());
            PlayerDataRepository playerData = new PlayerDataRepository(
                    tempDir.resolve("players"), store, migrations, 64);
            PlatformScheduler scheduler = mock(PlatformScheduler.class);
            MessageService messages = new MessageService(tempDir, store, n -> null);
            PermissionService permissions = new PermissionService();
            CommandRegistry commands = mock(CommandRegistry.class);
            GuiEngine gui = mock(GuiEngine.class);
            ServiceRegistry services = new ServiceRegistry();
            ModuleContext ctx = new ModuleContext(
                    "combat", null, tempDir, scheduler, store, playerData, backups, migrations,
                    configManager, messages, permissions, commands, new CooldownTracker(),
                    gui, audit, services, log
            );

            CombatModule module = new CombatModule();
            module.onEnable(ctx);
            assertTrue(services.find(dev.melondev.meloncore.api.service.CombatService.class).isPresent());
            verify(commands).registerSubCommand(any(CombatCommand.class));
            assertTrue(services.find(dev.melondev.meloncore.api.service.CombatService.class)
                    .orElseThrow().isPvpEnabled());

            module.onDisable();
            assertTrue(services.find(dev.melondev.meloncore.api.service.CombatService.class).isEmpty());
            verify(commands).unregisterSubCommand("combat");
        }
    }

    @Test
    void combatBanStorePersistsUuidKeyedEntriesAndConsumesExpired(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("combat-ban-test");
        Path path = tempDir.resolve("data").resolve("combat-bans.yml");
        UUID playerId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-18T12:00:00Z");
        try (YamlFileStore store = new YamlFileStore(log)) {
            CombatBanStore bans = new CombatBanStore(path, store);
            bans.put(playerId, "Logger", now.plusSeconds(300), "Combat logging");
            store.awaitPath(path, 5, TimeUnit.SECONDS);
            assertTrue(Files.exists(path));

            CombatBanStore reloaded = new CombatBanStore(path, store);
            CombatBanStore.BanRecord active = reloaded.activeBan(playerId, now).orElseThrow();
            assertEquals(playerId, active.playerId());
            assertEquals("Logger", active.playerName());
            assertEquals("Combat logging", active.reason());
            assertEquals(300, active.remainingSeconds(now));
            assertTrue(reloaded.consumeExpired(playerId, now).isEmpty());
            assertTrue(reloaded.activeBan(playerId, now.plusSeconds(301)).isEmpty());

            CombatBanStore.BanRecord expired = reloaded.consumeExpired(playerId, now.plusSeconds(301)).orElseThrow();
            assertEquals("Logger", expired.playerName());
            assertFalse(reloaded.hasAnyRecord(playerId));
        }
    }
}
