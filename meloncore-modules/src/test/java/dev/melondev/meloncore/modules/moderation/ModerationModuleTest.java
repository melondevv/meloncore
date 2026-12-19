package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.api.model.PunishmentRecord;
import dev.melondev.meloncore.api.service.ModerationService;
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
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModerationModuleTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    // ------------------------------------------------------------------
    // Duration parsing
    // ------------------------------------------------------------------

    @Test
    void durationParserSupportsCommonUnitsAndCombinedForms() {
        assertEquals(600L, DurationParser.parse("10m").getSeconds());
        assertEquals(7200L, DurationParser.parse("2h").getSeconds());
        assertEquals(604800L, DurationParser.parse("7d").getSeconds());
        assertEquals(Duration.ofDays(1).plusHours(12).getSeconds(), DurationParser.parse("1d12h").getSeconds());
        assertEquals(Duration.ofDays(7).plusHours(2).getSeconds(), DurationParser.parse("1w2h").getSeconds());
        assertEquals("1d2h3m4s", DurationParser.format(Duration.ofDays(1).plusHours(2).plusMinutes(3).plusSeconds(4)));
        assertEquals("10m", DurationParser.format(Duration.ofMinutes(10)));
    }

    @Test
    void durationParserRejectsMalformedAndNonPositiveInputs() {
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("abc"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("10x"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("-5m"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("0m"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse(""));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("10"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("10m5"));
        assertTrue(DurationParser.parseOptional("10x").isEmpty());
        assertTrue(DurationParser.parseOptional("2h").isPresent());
    }

    // ------------------------------------------------------------------
    // Config validation
    // ------------------------------------------------------------------

    @Test
    void configValidationAcceptsValidConfiguration() throws Exception {
        YamlConfiguration cfg = yaml("""
                schema-version: 1
                enabled: true
                punishments:
                  allow-op-bypass: false
                  default-ban-reason: "Rule break"
                  default-mute-reason: "Spam"
                  default-kick-reason: "Kicked"
                vanish:
                  container-preview: true
                chat-filter:
                  enabled: true
                  cooldown-millis: 1500
                  blocked-words:
                    - "badword"
                command-blocker:
                  enabled: true
                  blocked-commands:
                    - "op"
                    - "gamemode creative"
                broadcast:
                  default-mode: "chat"
                  title-fade-in-ticks: 10
                  title-stay-ticks: 60
                  title-fade-out-ticks: 10
                maintenance:
                  enabled: false
                  kick-message: "Maintenance"
                whitelist-plus:
                  enabled: false
                  kick-message: "Not whitelisted"
                inventory:
                  save-mirror-on-quit: true
                """);
        ValidationResult result = new ModerationModule().validateConfig(cfg);
        assertTrue(result.isValid(), () -> "Expected valid config, errors: " + result.errors());
        ModerationConfig parsed = ModerationConfig.from(cfg);
        assertFalse(parsed.allowOpBypass());
        assertEquals(1500L, parsed.chatCooldownMillis());
        assertEquals(List.of("badword"), parsed.blockedWords());
        assertEquals("chat", parsed.defaultBroadcastMode());
    }

    @Test
    void configValidationRejectsMalformedValues() throws Exception {
        ModerationModule module = new ModerationModule();

        ValidationResult negativeCooldown = module.validateConfig(yaml("chat-filter:\n  cooldown-millis: -10\n"));
        assertFalse(negativeCooldown.isValid());
        assertTrue(negativeCooldown.errors().stream().anyMatch(e -> e.contains("cooldown-millis")));

        ValidationResult nonIntCooldown = module.validateConfig(yaml("chat-filter:\n  cooldown-millis: fast\n"));
        assertFalse(nonIntCooldown.isValid());

        ValidationResult badWords = module.validateConfig(yaml("chat-filter:\n  blocked-words: nope\n"));
        assertFalse(badWords.isValid());

        ValidationResult blankWord = module.validateConfig(yaml("chat-filter:\n  blocked-words:\n    - \"\"\n"));
        assertFalse(blankWord.isValid());

        ValidationResult badCommands = module.validateConfig(yaml("command-blocker:\n  blocked-commands:\n    - 123\n"));
        assertFalse(badCommands.isValid());

        ValidationResult badMode = module.validateConfig(yaml("broadcast:\n  default-mode: shout\n"));
        assertFalse(badMode.isValid());

        ValidationResult badTicks = module.validateConfig(yaml("broadcast:\n  title-stay-ticks: 999\n"));
        assertFalse(badTicks.isValid());

        ValidationResult badBoolean = module.validateConfig(yaml("maintenance:\n  enabled: perhaps\n"));
        assertFalse(badBoolean.isValid());

        ValidationResult blankReason = module.validateConfig(yaml("punishments:\n  default-ban-reason: \"\"\n"));
        assertFalse(blankReason.isValid());
    }

    // ------------------------------------------------------------------
    // Punishment store & expiry
    // ------------------------------------------------------------------

    @Test
    void banAndMuteExpiryAreEnforcedAndPersisted() throws Exception {
        PunishmentStore store = new PunishmentStore();
        UUID playerId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        PunishmentRecord permanentBan = record("ban-1", PunishmentRecord.Type.BAN, playerId,
                actorId, T0, null);
        PunishmentRecord tempban = record("ban-2", PunishmentRecord.Type.TEMPBAN, playerId,
                actorId, T0.plusSeconds(1), T0.plus(Duration.ofMinutes(10)));
        PunishmentRecord tempMute = record("mute-1", PunishmentRecord.Type.TEMPMUTE, playerId,
                actorId, T0, T0.plus(Duration.ofMinutes(5)));

        store.add(permanentBan);
        store.add(tempban);
        store.add(tempMute);

        // Latest active ban wins while within expiry window
        assertTrue(store.activeBan(playerId, T0.plus(Duration.ofMinutes(2))).isPresent());
        assertEquals("ban-2", store.activeBan(playerId, T0.plus(Duration.ofMinutes(2))).orElseThrow().id());
        assertTrue(store.activeBan(playerId, T0.plus(Duration.ofDays(500))).isPresent());
        assertEquals("ban-1", store.activeBan(playerId, T0.plus(Duration.ofDays(500))).orElseThrow().id());

        // Mute expires after 5 minutes
        assertTrue(store.activeMute(playerId, T0.plus(Duration.ofMinutes(4))).isPresent());
        assertTrue(store.activeMute(playerId, T0.plus(Duration.ofMinutes(6))).isEmpty());

        // Expiry sweep marks expired temporary records inactive
        assertTrue(store.expireInactive(T0.plus(Duration.ofMinutes(6))));
        assertEquals(1, store.history(playerId).stream().filter(r -> !r.active()).count());
        assertFalse(store.expireInactive(T0.plus(Duration.ofMinutes(6))));

        // Persistence round-trip preserves history
        YamlConfiguration yaml = new YamlConfiguration();
        store.writeTo(yaml);
        PunishmentStore reloaded = new PunishmentStore();
        reloaded.load(yaml);
        assertEquals(3, reloaded.history(playerId).size());
        assertTrue(reloaded.activeBan(playerId, T0.plus(Duration.ofDays(1))).isPresent());
        assertTrue(reloaded.activeMute(playerId, T0.plus(Duration.ofMinutes(6))).isEmpty());

        // Revocation clears active mute
        PunishmentStore revokeStore = new PunishmentStore();
        revokeStore.add(tempMute);
        int revoked = revokeStore.revoke(playerId, java.util.Set.of(PunishmentRecord.Type.MUTE,
                PunishmentRecord.Type.TEMPMUTE), "Admin", T0.plus(Duration.ofMinutes(1)));
        assertEquals(1, revoked);
        assertTrue(revokeStore.activeMute(playerId, T0.plus(Duration.ofMinutes(2))).isEmpty());
        PunishmentRecord revokedRecord = revokeStore.history(playerId).get(0);
        assertFalse(revokedRecord.active());
        assertEquals("Admin", revokedRecord.revokedBy());
        assertNotNull(revokedRecord.revokedAt());
        assertEquals(0, revokeStore.revoke(playerId, java.util.Set.of(PunishmentRecord.Type.MUTE),
                "Admin", T0.plus(Duration.ofMinutes(2))));
    }

    @Test
    void whitelistPlusStorePersistsSafeEntries() {
        WhitelistPlusStore store = new WhitelistPlusStore();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertTrue(store.add(first, "Alice"));
        assertFalse(store.add(first, "Alice"));
        store.add(second, "Bob");
        assertTrue(store.contains(first));
        assertEquals(2, store.size());

        YamlConfiguration yaml = new YamlConfiguration();
        store.writeTo(yaml);
        WhitelistPlusStore loaded = new WhitelistPlusStore();
        loaded.load(yaml);
        assertEquals(2, loaded.size());
        assertTrue(loaded.contains(second));
        assertEquals(Optional.of("Bob"), loaded.nameOf(second));

        Optional<WhitelistPlusStore.Entry> byName = loaded.removeByName("alice");
        assertTrue(byName.isPresent());
        assertEquals(first, byName.get().uuid());
        assertFalse(loaded.contains(first));

        loaded.add(first, "Alice");
        assertTrue(loaded.remove(first).isPresent());
        assertTrue(loaded.snapshot().stream().noneMatch(entry -> entry.uuid().equals(first)));
    }

    // ------------------------------------------------------------------
    // Command blocker
    // ------------------------------------------------------------------

    @Test
    void commandBlockerMatchesRootsSubcommandsNamespacesAndWildcards() {
        List<String> patterns = List.of("op", "gamemode creative", "warp *", "bukkit:plugins");

        assertTrue(CommandBlocker.isBlocked(patterns, "/op"));
        assertTrue(CommandBlocker.isBlocked(patterns, "OP SomePlayer"));
        assertTrue(CommandBlocker.isBlocked(patterns, "/minecraft:op"));
        assertTrue(CommandBlocker.isBlocked(patterns, "/gamemode creative"));
        assertTrue(CommandBlocker.isBlocked(patterns, "/gamemode creative 2"));
        assertTrue(CommandBlocker.isBlocked(patterns, "GAMEMODE CREATIVE"));
        assertTrue(CommandBlocker.isBlocked(patterns, "/warp spawn"));
        assertTrue(CommandBlocker.isBlocked(patterns, "/bukkit:plugins"));
        assertTrue(CommandBlocker.isBlocked(patterns, "//op"));

        assertFalse(CommandBlocker.isBlocked(patterns, "/give diamond 1"));
        assertFalse(CommandBlocker.isBlocked(patterns, "/gamemode survival"));
        assertFalse(CommandBlocker.isBlocked(patterns, "/warp"));
        assertFalse(CommandBlocker.isBlocked(patterns, "/plugins"));
        assertFalse(CommandBlocker.isBlocked(List.of(), "/op"));
        assertFalse(CommandBlocker.isBlocked(patterns, ""));
    }

    // ------------------------------------------------------------------
    // Chat filter
    // ------------------------------------------------------------------

    @Test
    void chatFilterDetectsBlockedWordsAndEnforcesCooldown() {
        ChatFilter filter = new ChatFilter(List.of("badword", "free rank"), 1000L);
        UUID player = UUID.randomUUID();

        assertTrue(filter.findBlockedWord("This has a BadWord inside").isPresent());
        assertTrue(filter.findBlockedWord("join for FREE RANK now").isPresent());
        assertTrue(filter.findBlockedWord("hello world").isEmpty());
        assertTrue(filter.findBlockedWord("badwords").isEmpty());

        assertEquals(0L, filter.checkAndRecord(player, 10_000L));
        long remaining = filter.checkAndRecord(player, 10_400L);
        assertEquals(600L, remaining);
        assertEquals(0L, filter.checkAndRecord(player, 11_000L));

        UUID other = UUID.randomUUID();
        assertEquals(0L, filter.checkAndRecord(other, 10_200L));

        filter.clear(player);
        assertEquals(0L, filter.checkAndRecord(player, 10_500L));
        filter.clearAll();
        assertEquals(0, filter.trackedPlayers());
        assertEquals(1000L, filter.cooldownMillis());
    }

    // ------------------------------------------------------------------
    // Module integration: service registration & exemption protection
    // ------------------------------------------------------------------

    @Test
    void moduleRegistersServiceAndProtectsExemptStaff() throws Exception {
        YamlConfiguration cfg = yaml("""
                schema-version: 1
                enabled: true
                punishments:
                  allow-op-bypass: false
                """);
        PermissionService permissions = new PermissionService();
        ServiceRegistry services = new ServiceRegistry();

        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        when(scheduler.runGlobalTimer(any(Runnable.class), anyLong(), anyLong())).thenReturn(ScheduledHandle.NOOP);
        YamlFileStore storage = mock(YamlFileStore.class);
        when(storage.loadSafe(any(Path.class))).thenReturn(new YamlConfiguration());
        ConfigManager configManager = mock(ConfigManager.class);
        when(configManager.moduleConfig("moderation")).thenReturn(cfg);
        CommandRegistry commands = mock(CommandRegistry.class);
        MessageService messages = mock(MessageService.class);

        ModuleContext ctx = new ModuleContext(
                "moderation",
                null,
                Path.of(System.getProperty("java.io.tmpdir")),
                scheduler,
                storage,
                mock(PlayerDataRepository.class),
                mock(BackupManager.class),
                mock(MigrationRegistry.class),
                configManager,
                messages,
                permissions,
                commands,
                mock(CooldownTracker.class),
                mock(GuiEngine.class),
                mock(AuditLogService.class),
                services,
                Logger.getLogger("moderation-test")
        );

        ModerationModule module = new ModerationModule();
        module.onEnable(ctx);
        try {
            assertTrue(services.find(ModerationService.class).isPresent());
            assertTrue(services.find(ModerationService.class).get() == module);
            assertFalse(module.isMuted(UUID.randomUUID()));
            assertFalse(module.isVanished(UUID.randomUUID()));

            UUID targetId = UUID.randomUUID();
            Player target = mock(Player.class);
            when(target.getName()).thenReturn("ExemptStaff");
            when(target.hasPermission(ModerationModule.EXEMPT_PERMISSION)).thenReturn(true);

            Player actor = mock(Player.class);
            when(actor.getName()).thenReturn("Mod");
            when(actor.isPermissionSet(ModerationModule.EXEMPT_BYPASS_PERMISSION)).thenReturn(false);
            when(actor.hasPermission(ModerationModule.EXEMPT_BYPASS_PERMISSION)).thenReturn(false);

            assertFalse(module.canPunish(actor, targetId, target));

            Player bypassActor = mock(Player.class);
            when(bypassActor.getName()).thenReturn("SuperAdmin");
            when(bypassActor.isPermissionSet(ModerationModule.EXEMPT_BYPASS_PERMISSION)).thenReturn(true);
            when(bypassActor.hasPermission(ModerationModule.EXEMPT_BYPASS_PERMISSION)).thenReturn(true);
            when(bypassActor.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(false);
            when(bypassActor.getEffectivePermissions()).thenReturn(java.util.Set.of());

            assertTrue(module.canPunish(bypassActor, targetId, target));

            ConsoleCommandSender console = mock(ConsoleCommandSender.class);
            assertTrue(module.canPunish(console, targetId, target));

            Player regularTarget = mock(Player.class);
            when(regularTarget.getName()).thenReturn("Regular");
            when(regularTarget.hasPermission(ModerationModule.EXEMPT_PERMISSION)).thenReturn(false);
            assertTrue(module.canPunish(actor, UUID.randomUUID(), regularTarget));
        } finally {
            module.onDisable();
        }
        assertTrue(services.find(ModerationService.class).isEmpty());
    }

    @Test
    void moduleMetadataIsStable() {
        ModerationModule module = new ModerationModule();
        assertEquals("moderation", module.id());
        assertNotNull(module.displayName());
        assertNotNull(module.description());
    }

    private static PunishmentRecord record(
            String id,
            PunishmentRecord.Type type,
            UUID targetId,
            UUID actorId,
            Instant issuedAt,
            Instant expiresAt
    ) {
        return new PunishmentRecord(id, type, targetId, "Target", actorId, "Actor",
                "reason", issuedAt, expiresAt, true, null, null);
    }

    private static YamlConfiguration yaml(String content) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(content);
        return yaml;
    }
}
