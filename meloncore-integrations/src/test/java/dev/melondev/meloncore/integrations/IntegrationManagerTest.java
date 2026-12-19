package dev.melondev.meloncore.integrations;

import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.api.service.RestrictionService;
import dev.melondev.meloncore.api.service.StatsService;
import dev.melondev.meloncore.api.service.TeleportService;
import dev.melondev.meloncore.api.service.WorldRuleService;
import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import dev.melondev.meloncore.integrations.discordsrv.DiscordSrvBridge;
import dev.melondev.meloncore.integrations.placeholders.PlaceholderResolver;
import dev.melondev.meloncore.integrations.protocollib.ProtocolLibStatus;
import dev.melondev.meloncore.integrations.worldedit.WorldEditSelectionService;
import dev.melondev.meloncore.integrations.worldguard.WorldGuardRegionService;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntegrationManagerTest {

    private static final Logger LOG = Logger.getLogger("meloncore-integrations-test");
    private static final Set<String> EXPECTED_KEYS = Set.of(
            "luckperms",
            "placeholderapi",
            "miniplaceholders",
            "worldguard",
            "worldedit",
            "discordsrv",
            "protocollib"
    );

    @Test
    void initializeAndShutdownSucceedCleanlyWhenAllOptionalPluginsAbsent(@TempDir Path tempDir) throws Exception {
        JavaPlugin plugin = mockPluginWithNoOptionalPlugins();

        BackupManager backups = new BackupManager(tempDir, LOG, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), LOG);
        try (YamlFileStore store = new YamlFileStore(LOG);
             AuditLogService auditLog = new AuditLogService(tempDir.resolve("logs"), LOG)) {
            ConfigManager configManager = new ConfigManager(tempDir, store, migrations, resource -> null, LOG);
            PermissionService permissions = new PermissionService();
            ServiceRegistry services = new ServiceRegistry();

            IntegrationManager manager = new IntegrationManager(
                    plugin, configManager, permissions, auditLog, services, LOG);

            assertDoesNotThrow(manager::initializeAll);
            Map<String, Boolean> active = manager.activeIntegrations();
            assertEquals(EXPECTED_KEYS, active.keySet());
            for (Map.Entry<String, Boolean> entry : active.entrySet()) {
                assertFalse(entry.getValue(), "Bridge " + entry.getKey() + " must be inactive when plugin is absent");
            }

            ProtocolLibStatus protocolStatus = services.require(ProtocolLibStatus.class);
            assertFalse(protocolStatus.available());
            assertEquals("not-installed", protocolStatus.version());
            assertTrue(services.find(WorldGuardRegionService.class).isEmpty());
            assertTrue(services.find(WorldEditSelectionService.class).isEmpty());
            assertTrue(permissions.prefix(UUID.randomUUID()).isEmpty());
            assertTrue(permissions.primaryGroup(UUID.randomUUID()).isEmpty());

            assertDoesNotThrow(manager::shutdownAll);
            assertTrue(manager.activeIntegrations().isEmpty());
            assertTrue(services.find(ProtocolLibStatus.class).isEmpty());
            assertDoesNotThrow(manager::shutdownAll);
        }
    }

    @Test
    void masterToggleDisabledSkipsAllBridgesAndReportsDisabledStatus(@TempDir Path tempDir) throws Exception {
        JavaPlugin plugin = mockPluginWithNoOptionalPlugins();
        ConfigManager configManager = mock(ConfigManager.class);
        YamlConfiguration disabled = new YamlConfiguration();
        disabled.set("enabled", false);
        when(configManager.moduleConfig("integrations")).thenReturn(disabled);

        try (AuditLogService auditLog = new AuditLogService(tempDir.resolve("logs"), LOG)) {
            ServiceRegistry services = new ServiceRegistry();
            IntegrationManager manager = new IntegrationManager(
                    plugin, configManager, new PermissionService(), auditLog, services, LOG);

            assertDoesNotThrow(manager::initializeAll);
            assertEquals(EXPECTED_KEYS, manager.activeIntegrations().keySet());
            assertTrue(manager.activeIntegrations().values().stream().noneMatch(Boolean::booleanValue));
            assertEquals("disabled", services.require(ProtocolLibStatus.class).version());
            assertFalse(services.require(ProtocolLibStatus.class).available());
            assertDoesNotThrow(manager::shutdownAll);
        }
    }

    @Test
    void placeholderFormattingIsDeterministic() {
        assertEquals("0s", PlaceholderResolver.formatDuration(0));
        assertEquals("0s", PlaceholderResolver.formatDuration(-15));
        assertEquals("59s", PlaceholderResolver.formatDuration(59));
        assertEquals("1m 5s", PlaceholderResolver.formatDuration(65));
        assertEquals("1h", PlaceholderResolver.formatDuration(3600));
        assertEquals("1h 1m 1s", PlaceholderResolver.formatDuration(3661));
        assertEquals("1d 1h 1m 1s", PlaceholderResolver.formatDuration(90061));

        assertEquals("0.00", PlaceholderResolver.formatKdr(0, 0));
        assertEquals("5.00", PlaceholderResolver.formatKdr(5, 0));
        assertEquals("2.50", PlaceholderResolver.formatKdr(10, 4));
        assertEquals("0.00", PlaceholderResolver.formatKdr(-3, 2));

        assertEquals("true", PlaceholderResolver.formatBoolean(true));
        assertEquals("false", PlaceholderResolver.formatBoolean(false));
    }

    @Test
    void resolverReadsLiveServicesAndFallsBackWhenAbsent() {
        UUID playerId = UUID.randomUUID();
        ServiceRegistry services = new ServiceRegistry();

        StatsService stats = mock(StatsService.class);
        when(stats.snapshot(playerId)).thenReturn(new PlayerStatsSnapshot(
                playerId, "Alex", 10, 4, 3, 7, 0, 0, 0, 3661, Set.of()));
        services.register(StatsService.class, stats);

        TeleportService teleport = mock(TeleportService.class);
        HomeRecord home = new HomeRecord(playerId, "base", "world", 0, 64, 0, 0, 0, Instant.now());
        when(teleport.homes(playerId)).thenReturn(List.of(home));
        services.register(TeleportService.class, teleport);

        CombatService combat = mock(CombatService.class);
        CombatTagSnapshot tag = new CombatTagSnapshot(
                playerId, UUID.randomUUID(), Instant.now().plusSeconds(30), "test");
        when(combat.isInCombat(playerId)).thenReturn(true);
        when(combat.getTag(playerId)).thenReturn(Optional.of(tag));
        when(combat.isPvpEnabled()).thenReturn(false);
        when(combat.isGraceActive()).thenReturn(true);
        when(combat.graceRemainingSeconds()).thenReturn(45L);
        services.register(CombatService.class, combat);

        ModerationService moderation = mock(ModerationService.class);
        when(moderation.isVanished(playerId)).thenReturn(true);
        services.register(ModerationService.class, moderation);

        RestrictionService restrictions = mock(RestrictionService.class);
        when(restrictions.isAfk(playerId)).thenReturn(true);
        services.register(RestrictionService.class, restrictions);

        PlaceholderResolver resolver = new PlaceholderResolver(services);
        OfflinePlayer offline = mock(OfflinePlayer.class);
        when(offline.getUniqueId()).thenReturn(playerId);

        assertEquals("10", resolver.resolvePapi(offline, "kills"));
        assertEquals("4", resolver.resolvePapi(offline, "deaths"));
        assertEquals("2.50", resolver.resolvePapi(offline, "kdr"));
        assertEquals("3", resolver.resolvePapi(offline, "streak"));
        assertEquals("7", resolver.resolvePapi(offline, "best_streak"));
        assertEquals("1h 1m 1s", resolver.resolvePapi(offline, "playtime"));
        assertEquals("true", resolver.resolvePapi(offline, "in_combat"));
        long combatSeconds = Long.parseLong(resolver.resolvePapi(offline, "combat_seconds"));
        assertTrue(combatSeconds >= 25L && combatSeconds <= 30L);
        assertEquals("1", resolver.resolvePapi(offline, "homes_count"));
        assertEquals("true", resolver.resolvePapi(offline, "vanished"));
        assertEquals("true", resolver.resolvePapi(offline, "afk"));
        assertEquals("true", resolver.resolvePapi(offline, "grace_active"));
        assertEquals("45", resolver.resolvePapi(offline, "grace_seconds"));
        assertEquals("false", resolver.resolvePapi(offline, "pvp_enabled"));
        assertEquals("10", resolver.resolvePapi(offline, " KILLS "));
        assertNull(resolver.resolvePapi(offline, "unknown_placeholder"));

        PlaceholderResolver empty = new PlaceholderResolver(new ServiceRegistry());
        assertEquals("0", empty.resolvePapi(null, "kills"));
        assertEquals("0.00", empty.resolvePapi(null, "kdr"));
        assertEquals("0s", empty.resolvePapi(null, "playtime"));
        assertEquals("false", empty.resolvePapi(null, "in_combat"));
        assertEquals("0", empty.resolvePapi(null, "combat_seconds"));
        assertEquals("0", empty.resolvePapi(null, "homes_count"));
        assertEquals("false", empty.resolvePapi(null, "vanished"));
        assertEquals("false", empty.resolvePapi(null, "afk"));
        assertEquals("false", empty.resolvePapi(null, "grace_active"));
        assertEquals("0", empty.resolvePapi(null, "grace_seconds"));
        assertEquals("false", empty.resolvePapi(null, "pvp_enabled"));
    }

    @Test
    void gracePlaceholdersFallBackToWorldRuleServiceWhenCombatServiceAbsent() {
        ServiceRegistry services = new ServiceRegistry();
        WorldRuleService rules = mock(WorldRuleService.class);
        when(rules.isGracePeriodActive()).thenReturn(true);
        when(rules.graceRemainingSeconds()).thenReturn(90L);
        services.register(WorldRuleService.class, rules);

        PlaceholderResolver resolver = new PlaceholderResolver(services);
        assertEquals("true", resolver.graceActive(null));
        assertEquals("90", resolver.graceSeconds(null));
    }

    @Test
    void discordAuditFormattingSanitizesMentionsAndTruncates() {
        AuditEntry entry = new AuditEntry(
                Instant.parse("2026-12-18T12:00:00Z"),
                UUID.randomUUID(),
                "Staff\nName",
                "moderation",
                "ban",
                "BadGuy",
                "details @everyone @here"
        );
        String formatted = DiscordSrvBridge.formatEntry(entry);
        assertFalse(formatted.contains("\n"));
        assertTrue(formatted.contains("Staff Name"));
        assertFalse(formatted.contains("@everyone"));
        assertFalse(formatted.contains("@here"));
        assertTrue(formatted.contains("@ everyone"));
        assertTrue(formatted.contains("moderation"));
        assertTrue(formatted.length() <= 1800);

        String truncated = DiscordSrvBridge.truncate("x".repeat(5000), 1800);
        assertEquals(1800, truncated.length());
        assertTrue(truncated.endsWith("..."));
        assertEquals("abc", DiscordSrvBridge.truncate("abc", 10));
    }

    private static JavaPlugin mockPluginWithNoOptionalPlugins() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        Server server = mock(Server.class);
        PluginManager pluginManager = mock(PluginManager.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getPluginManager()).thenReturn(pluginManager);
        when(pluginManager.getPlugin(anyString())).thenReturn(null);
        when(pluginManager.isPluginEnabled(anyString())).thenReturn(false);
        return plugin;
    }
}
