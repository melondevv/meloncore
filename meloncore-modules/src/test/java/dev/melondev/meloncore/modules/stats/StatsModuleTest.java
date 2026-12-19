package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.model.LeaderboardEntry;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.api.service.StatsService;
import dev.melondev.meloncore.core.command.CommandRegistry;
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
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StatsModuleTest {

    private static final Logger LOG = Logger.getLogger("meloncore-stats-test");

    // ------------------------------------------------------------------
    // Fixture
    // ------------------------------------------------------------------

    private static final class Fixture implements AutoCloseable {
        final YamlFileStore store;
        final PlayerDataRepository repo;
        final StatsManager manager;
        final AtomicLong clock = new AtomicLong(1_000_000L);

        Fixture(Path dir, YamlConfiguration yaml) {
            this(dir, yaml, new ArrayList<>());
        }

        Fixture(Path dir, YamlConfiguration yaml, List<String> events) {
            BackupManager backups = new BackupManager(dir.resolve("backups"), LOG, 5);
            MigrationRegistry migrations = new MigrationRegistry(backups, dir.resolve("logs"), LOG);
            this.store = new YamlFileStore(LOG);
            this.repo = new PlayerDataRepository(dir.resolve("players"), store, migrations, 128);
            StatsSettings settings = StatsSettings.from(yaml);
            this.manager = new StatsManager(
                    repo,
                    store,
                    dir.resolve("data").resolve("leaderboards.yml"),
                    settings,
                    clock::get,
                    (uuid, achievement) -> events.add(achievement.id()),
                    LOG
            );
        }

        @Override
        public void close() {
            store.close();
        }
    }

    private static YamlConfiguration testYaml() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", 1);
        yaml.set("enabled", true);
        yaml.set("persistence.flush-interval-seconds", 30);
        yaml.set("persistence.save-on-quit", true);
        yaml.set("persistence.save-on-disable", true);
        yaml.set("leaderboards.rebuild-interval-seconds", 60);
        yaml.set("leaderboards.size", 50);
        yaml.set("leaderboards.persist", true);
        yaml.set("leaderboards.metrics", List.of(
                "kills", "deaths", "kdr", "best-streak", "mob-kills",
                "blocks-broken", "blocks-placed", "playtime"));

        yaml.set("achievements.first-blood.title", "First Blood");
        yaml.set("achievements.first-blood.description", "Land your first kill.");
        yaml.set("achievements.first-blood.metric", "kills");
        yaml.set("achievements.first-blood.threshold", 1);
        yaml.set("achievements.first-blood.icon", "IRON_SWORD");

        yaml.set("achievements.slayer.title", "Slayer");
        yaml.set("achievements.slayer.description", "Defeat three players.");
        yaml.set("achievements.slayer.metric", "kills");
        yaml.set("achievements.slayer.threshold", 3);
        yaml.set("achievements.slayer.icon", "DIAMOND_SWORD");

        yaml.set("achievements.miner.title", "Deep Miner");
        yaml.set("achievements.miner.description", "Break five blocks.");
        yaml.set("achievements.miner.metric", "blocks-broken");
        yaml.set("achievements.miner.threshold", 5);
        yaml.set("achievements.miner.icon", "DIAMOND_PICKAXE");
        return yaml;
    }

    private static void seedPlayer(Fixture f, UUID id, String name, long kills, long deaths,
                                   long currentStreak, long bestStreak, long mobKills,
                                   long broken, long placed, long playtime) throws Exception {
        PlayerStatsSnapshot snapshot = new PlayerStatsSnapshot(
                id, name, kills, deaths, currentStreak, bestStreak,
                mobKills, broken, placed, playtime, Set.of());
        f.repo.updateAndSave(id, yaml -> StatsYaml.writeSnapshot(yaml, snapshot))
                .get(5, TimeUnit.SECONDS);
        f.store.awaitPath(f.repo.fileFor(id), 5, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------
    // KDR math
    // ------------------------------------------------------------------

    @Test
    void kdrHandlesZeroDeathsAndFractionalRatios() {
        UUID id = UUID.randomUUID();
        PlayerStatsSnapshot noDeaths = new PlayerStatsSnapshot(
                id, "Steve", 12, 0, 4, 4, 0, 0, 0, 0, Set.of());
        assertEquals(12.0d, noDeaths.kdr(), 1e-9);

        PlayerStatsSnapshot ratio = new PlayerStatsSnapshot(
                id, "Steve", 10, 4, 0, 0, 0, 0, 0, 0, Set.of());
        assertEquals(2.5d, ratio.kdr(), 1e-9);

        PlayerStatsSnapshot noKillsNoDeaths = new PlayerStatsSnapshot(
                id, "Steve", 0, 0, 0, 0, 0, 0, 0, 0, Set.of());
        assertEquals(0.0d, noKillsNoDeaths.kdr(), 1e-9);
    }

    @Test
    void statsManagerTracksKillsAndDeathsForKdr(@TempDir Path dir) {
        try (Fixture f = new Fixture(dir, testYaml())) {
            UUID id = UUID.randomUUID();
            f.manager.loadForJoin(id, "Alex");
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerDeath(id);
            f.manager.recordPlayerDeath(id);

            PlayerStatsSnapshot snapshot = f.manager.snapshot(id);
            assertEquals(4, snapshot.kills());
            assertEquals(2, snapshot.deaths());
            assertEquals(2.0d, snapshot.kdr(), 1e-9);
        }
    }

    // ------------------------------------------------------------------
    // Streak reset on death
    // ------------------------------------------------------------------

    @Test
    void killStreakResetsOnDeathWhileBestStreakIsPreserved(@TempDir Path dir) {
        try (Fixture f = new Fixture(dir, testYaml())) {
            UUID id = UUID.randomUUID();
            f.manager.loadForJoin(id, "Kai");
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);

            PlayerStatsSnapshot beforeDeath = f.manager.snapshot(id);
            assertEquals(3, beforeDeath.currentKillStreak());
            assertEquals(3, beforeDeath.bestKillStreak());

            f.manager.recordPlayerDeath(id);
            PlayerStatsSnapshot afterDeath = f.manager.snapshot(id);
            assertEquals(0, afterDeath.currentKillStreak());
            assertEquals(3, afterDeath.bestKillStreak());
            assertEquals(1, afterDeath.deaths());

            f.manager.recordPlayerKill(id);
            PlayerStatsSnapshot afterRebuild = f.manager.snapshot(id);
            assertEquals(1, afterRebuild.currentKillStreak());
            assertEquals(3, afterRebuild.bestKillStreak());
            assertEquals(4, afterRebuild.kills());
        }
    }

    // ------------------------------------------------------------------
    // Achievement unlock idempotency
    // ------------------------------------------------------------------

    @Test
    void achievementUnlockFiresExactlyOncePerAchievement(@TempDir Path dir) {
        List<String> events = new ArrayList<>();
        try (Fixture f = new Fixture(dir, testYaml(), events)) {
            UUID id = UUID.randomUUID();
            f.manager.loadForJoin(id, "Mia");

            f.manager.recordPlayerKill(id);
            assertEquals(List.of("first-blood"), events);
            assertTrue(f.manager.hasAchievement(id, "first-blood"));
            assertTrue(f.manager.snapshot(id).unlockedAchievements().contains("first-blood"));

            // Already unlocked: repeat events must never re-fire or duplicate
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            assertEquals(List.of("first-blood", "slayer"), events,
                    "Slayer unlocks once at its threshold and never re-fires");
            assertEquals(1, events.stream().filter("first-blood"::equals).count());
            assertEquals(1, events.stream().filter("slayer"::equals).count());

            f.manager.reevaluateAchievements();
            assertEquals(List.of("first-blood", "slayer"), events,
                    "Re-evaluation must be idempotent for already unlocked achievements");

            List<String> unlocked = new ArrayList<>(f.manager.snapshot(id).unlockedAchievements());
            unlocked.sort(String::compareTo);
            assertEquals(List.of("first-blood", "slayer"), unlocked);
        }
    }

    @Test
    void blockBreakAchievementUnlocksAndPersistsOnFlush(@TempDir Path dir) throws Exception {
        UUID id = UUID.randomUUID();
        try (Fixture f = new Fixture(dir, testYaml())) {
            f.manager.loadForJoin(id, "Miner");
            for (int i = 0; i < 4; i++) {
                f.manager.recordBlockBreak(id);
            }
            assertFalse(f.manager.hasAchievement(id, "miner"));
            f.manager.recordBlockBreak(id);
            assertTrue(f.manager.hasAchievement(id, "miner"));

            f.manager.flushDirty();
            f.store.awaitPath(f.repo.fileFor(id), 5, TimeUnit.SECONDS);

            YamlConfiguration yaml = f.store.loadSafe(f.repo.fileFor(id));
            assertTrue(yaml.getStringList("achievements.unlocked").contains("miner"));
            assertEquals(5, yaml.getLong("stats.blocks-broken"));
        }
    }

    // ------------------------------------------------------------------
    // Leaderboard sorting & tie handling
    // ------------------------------------------------------------------

    @Test
    void leaderboardSortsDescendingAndBreaksTiesDeterministically(@TempDir Path dir) throws Exception {
        UUID alice = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID bob = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID charlie = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID dave = UUID.fromString("00000000-0000-0000-0000-000000000004");
        UUID sameNameLow = UUID.fromString("00000000-0000-0000-0000-000000000005");
        UUID sameNameHigh = UUID.fromString("00000000-0000-0000-0000-000000000006");

        try (Fixture f = new Fixture(dir, testYaml())) {
            seedPlayer(f, alice, "Alice", 10, 2, 0, 2, 0, 0, 0, 0);
            seedPlayer(f, bob, "Bob", 10, 4, 0, 1, 0, 0, 0, 0);
            seedPlayer(f, charlie, "Charlie", 10, 0, 0, 5, 0, 0, 0, 0);
            seedPlayer(f, dave, "Dave", 7, 0, 0, 0, 0, 0, 0, 0);
            seedPlayer(f, sameNameLow, "Dana", 6, 0, 0, 0, 0, 0, 0, 0);
            seedPlayer(f, sameNameHigh, "Dana", 6, 0, 0, 0, 0, 0, 0, 0);

            f.manager.rebuildLeaderboards();

            List<LeaderboardEntry> kills = f.manager.top("kills", 10);
            assertEquals(6, kills.size());
            // Same value (10) => case-insensitive name ascending: Alice, Bob, Charlie
            assertEquals("Alice", kills.get(0).playerName());
            assertEquals("Bob", kills.get(1).playerName());
            assertEquals("Charlie", kills.get(2).playerName());
            assertEquals("Dave", kills.get(3).playerName());
            // Same value AND same name => UUID string ascending
            assertEquals(sameNameLow, kills.get(4).playerId());
            assertEquals(sameNameHigh, kills.get(5).playerId());
            for (int i = 0; i < kills.size(); i++) {
                assertEquals(i + 1, kills.get(i).rank());
                assertEquals("kills", kills.get(i).metric());
            }

            // Limit + immutability
            List<LeaderboardEntry> top2 = f.manager.top("kills", 2);
            assertEquals(2, top2.size());
            assertEquals("Alice", top2.get(0).playerName());
            assertEquals("Bob", top2.get(1).playerName());
            assertThrows(UnsupportedOperationException.class, () -> kills.add(kills.get(0)));

            // KDR: Charlie 10.0, Dave 7.0, Dana 6.0 x2 (ties by UUID), Alice 5.0, Bob 2.5
            List<LeaderboardEntry> kdr = f.manager.top("kdr", 10);
            assertEquals(6, kdr.size());
            assertEquals("Charlie", kdr.get(0).playerName());
            assertEquals(10.0d, kdr.get(0).value(), 1e-9);
            assertEquals("Dave", kdr.get(1).playerName());
            assertEquals(7.0d, kdr.get(1).value(), 1e-9);
            assertEquals(sameNameLow, kdr.get(2).playerId());
            assertEquals(sameNameHigh, kdr.get(3).playerId());
            assertEquals(6.0d, kdr.get(2).value(), 1e-9);
            assertEquals("Alice", kdr.get(4).playerName());
            assertEquals("Bob", kdr.get(5).playerName());

            // Unknown metric / non-positive limit return empty safely
            assertTrue(f.manager.top("not-a-metric", 5).isEmpty());
            assertTrue(f.manager.top("kills", 0).isEmpty());
            assertTrue(f.manager.top("kills", -3).isEmpty());
        }
    }

    @Test
    void leaderboardPersistsSnapshotAndReloadsRoundTrip(@TempDir Path dir) throws Exception {
        UUID alice = UUID.fromString("00000000-0000-0000-0000-000000000011");
        UUID bob = UUID.fromString("00000000-0000-0000-0000-000000000012");

        try (Fixture f = new Fixture(dir, testYaml())) {
            seedPlayer(f, alice, "Alice", 12, 3, 2, 4, 9, 30, 20, 600);
            seedPlayer(f, bob, "Bob", 8, 1, 1, 1, 5, 10, 10, 1200);

            f.manager.rebuildLeaderboards();
            Path persisted = f.manager.leaderboardsFile();
            f.store.awaitPath(persisted, 5, TimeUnit.SECONDS);
            assertTrue(Files.exists(persisted), "Leaderboard snapshot must be persisted to data/leaderboards.yml");

            YamlConfiguration saved = f.store.loadSafe(persisted);
            assertEquals("Alice", saved.getMapList("metrics.kills").get(0).get("player-name"));

            Fixture reloaded = new Fixture(dir.resolve("second"), testYaml());
            try {
                // Point the new manager at the same persisted file
                StatsManager restored = new StatsManager(
                        reloaded.repo, reloaded.store, persisted, StatsSettings.from(testYaml()),
                        reloaded.clock::get, (id, a) -> {}, LOG);
                restored.loadPersistedLeaderboards();
                List<LeaderboardEntry> kills = restored.top("kills", 10);
                assertEquals(2, kills.size());
                assertEquals(alice, kills.get(0).playerId());
                assertEquals("Alice", kills.get(0).playerName());
                assertEquals(12.0d, kills.get(0).value(), 0.0d);
                assertEquals(1, kills.get(0).rank());
                assertEquals(bob, kills.get(1).playerId());
                List<LeaderboardEntry> playtime = restored.top("playtime", 10);
                assertEquals(2, playtime.size());
                assertEquals("Bob", playtime.get(0).playerName());
                assertEquals(1200.0d, playtime.get(0).value(), 0.0d);
                assertEquals("Alice", playtime.get(1).playerName());
            } finally {
                reloaded.close();
            }
        }
    }

    // ------------------------------------------------------------------
    // YAML persistence + batched flush + playtime
    // ------------------------------------------------------------------

    @Test
    void yamlPersistenceBatchesUntilFlushQuitAndTracksPlaytimeViaClockDelta(@TempDir Path dir) throws Exception {
        UUID id = UUID.randomUUID();
        try (Fixture f = new Fixture(dir, testYaml())) {
            f.manager.loadForJoin(id, "Steve");
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerKill(id);
            f.manager.recordPlayerDeath(id);
            f.manager.recordMobKill(id);
            f.manager.recordBlockBreak(id);
            f.manager.recordBlockBreak(id);
            f.manager.recordBlockBreak(id);
            f.manager.recordBlockPlace(id);

            // Mutations are in-memory only — zero synchronous disk writes before flush
            assertFalse(Files.exists(f.repo.fileFor(id)), "No disk write may happen on stat increments");

            f.clock.addAndGet(65_000L);
            assertEquals(1, f.manager.flushDirty());
            f.store.awaitPath(f.repo.fileFor(id), 5, TimeUnit.SECONDS);
            assertTrue(Files.exists(f.repo.fileFor(id)));

            YamlConfiguration yaml = f.store.loadSafe(f.repo.fileFor(id));
            assertEquals(2, yaml.getLong("stats.kills"));
            assertEquals(1, yaml.getLong("stats.deaths"));
            assertEquals(0, yaml.getLong("stats.current-streak"));
            assertEquals(2, yaml.getLong("stats.best-streak"));
            assertEquals(1, yaml.getLong("stats.mob-kills"));
            assertEquals(3, yaml.getLong("stats.blocks-broken"));
            assertEquals(1, yaml.getLong("stats.blocks-placed"));
            assertEquals("Steve", yaml.getString("stats.last-known-name"));
            assertEquals(65, yaml.getLong("stats.playtime-seconds"));
            assertTrue(yaml.getStringList("achievements.unlocked").contains("first-blood"));

            // Clean snapshot: second flush without changes/time advance persists nothing
            assertEquals(0, f.manager.flushDirty());

            // Quit credits more playtime, persists, and evicts the repository cache entry
            f.manager.recordBlockPlace(id);
            f.clock.addAndGet(10_000L);
            f.manager.recordQuit(id);
            assertEquals(0, f.manager.activeCount());
            f.store.awaitPath(f.repo.fileFor(id), 5, TimeUnit.SECONDS);
            assertEquals(0, f.repo.cachedCount());

            YamlConfiguration afterQuit = f.store.loadSafe(f.repo.fileFor(id));
            assertEquals(2, afterQuit.getLong("stats.blocks-placed"));
            assertEquals(75, afterQuit.getLong("stats.playtime-seconds"));

            // Offline service read works from persisted YAML without an active session
            StatsService service = new StatsServiceImpl(f.manager);
            PlayerStatsSnapshot offline = service.snapshot(id);
            assertEquals("Steve", offline.lastKnownName());
            assertEquals(2, offline.kills());
            assertEquals(1, offline.deaths());
            assertEquals(1, offline.mobKills());
            assertEquals(3, offline.blocksBroken());
            assertEquals(2, offline.blocksPlaced());
            assertEquals(75, offline.playtimeSeconds());
            assertTrue(service.hasAchievement(id, "first-blood"));
            assertTrue(service.hasAchievement(id, "slayer") == false);
        }
    }

    @Test
    void onlineOverlayWinsOverStaleDiskSnapshotDuringRebuild(@TempDir Path dir) throws Exception {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000021");
        try (Fixture f = new Fixture(dir, testYaml())) {
            seedPlayer(f, id, "OldName", 5, 1, 0, 0, 0, 0, 0, 0);
            f.manager.loadForJoin(id, "NewName");
            for (int i = 0; i < 8; i++) {
                f.manager.recordPlayerKill(id);
            }
            // Not flushed to disk yet; active state has 13 kills total
            f.manager.rebuildLeaderboards();
            List<LeaderboardEntry> kills = f.manager.top("kills", 5);
            assertEquals(1, kills.size());
            assertEquals("NewName", kills.get(0).playerName());
            assertEquals(13.0d, kills.get(0).value(), 0.0d);
        }
    }

    // ------------------------------------------------------------------
    // Config validation + clamping
    // ------------------------------------------------------------------

    @Test
    void validateConfigAcceptsDefaultStyleConfigAndRejectsMalformedValues() {
        ValidationResult valid = StatsSettings.validate(testYaml());
        assertTrue(valid.isValid(), "Default-shaped config must validate: " + valid.errors());

        YamlConfiguration badInterval = testYaml();
        badInterval.set("persistence.flush-interval-seconds", 0);
        ValidationResult intervalResult = StatsSettings.validate(badInterval);
        assertFalse(intervalResult.isValid());
        assertTrue(intervalResult.errors().stream().anyMatch(e -> e.contains("flush-interval-seconds")));

        YamlConfiguration malformed = testYaml();
        malformed.set("persistence.flush-interval-seconds", "often");
        malformed.set("leaderboards.rebuild-interval-seconds", 99999);
        malformed.set("leaderboards.size", 0);
        malformed.set("leaderboards.metrics", List.of("kills", "bogus-metric"));
        malformed.set("achievements.first-blood.metric", "not-a-stat");
        malformed.set("achievements.first-blood.threshold", 0);
        malformed.set("achievements.first-blood.icon", "NOT_A_REAL_MATERIAL");
        ValidationResult malformedResult = StatsSettings.validate(malformed);
        assertFalse(malformedResult.isValid());
        assertTrue(malformedResult.errors().size() >= 6,
                "All malformed fields should be reported: " + malformedResult.errors());

        YamlConfiguration invalidId = testYaml();
        invalidId.createSection("achievements.Invalid ID");
        invalidId.set("achievements.Invalid ID.title", "Bad");
        invalidId.set("achievements.Invalid ID.description", "Bad id");
        invalidId.set("achievements.Invalid ID.metric", "kills");
        invalidId.set("achievements.Invalid ID.threshold", 1);
        assertFalse(StatsSettings.validate(invalidId).isValid());

        YamlConfiguration empty = new YamlConfiguration();
        assertTrue(StatsSettings.validate(empty).isValid(),
                "Missing optional keys should fall back to defaults");
    }

    @Test
    void settingsParsingClampsBoundsAndFallsBackSafely() {
        YamlConfiguration yaml = testYaml();
        yaml.set("persistence.flush-interval-seconds", 0);
        yaml.set("leaderboards.rebuild-interval-seconds", 1);
        yaml.set("leaderboards.size", 99999);
        yaml.set("leaderboards.metrics", List.of("not-real"));
        yaml.set("achievements.first-blood.icon", "BROKEN_ICON");
        yaml.set("achievements.broken.title", "Broken");
        yaml.set("achievements.broken.description", "Skipped");
        yaml.set("achievements.broken.metric", "not-a-stat");
        yaml.set("achievements.broken.threshold", 5);

        StatsSettings settings = StatsSettings.from(yaml);
        assertEquals(StatsSettings.MIN_FLUSH_SECONDS, settings.flushIntervalSeconds());
        assertEquals(StatsSettings.MIN_LEADERBOARD_SECONDS, settings.leaderboardIntervalSeconds());
        assertEquals(StatsSettings.MAX_LEADERBOARD_SIZE, settings.leaderboardSize());
        assertEquals(Set.of(StatsMetric.values()), settings.leaderboardMetrics());
        assertEquals(3, settings.achievements().size(), "Unsupported achievement metric must be ignored");
        assertEquals("STONE", settings.achievements().get("first-blood").iconMaterial());
        assertFalse(settings.achievements().containsKey("broken"));
        assertEquals(List.of("first-blood", "miner", "slayer"),
                settings.achievementList().stream().map(AchievementRecord::id).sorted().toList());
    }

    // ------------------------------------------------------------------
    // Module lifecycle, service registration, permissions
    // ------------------------------------------------------------------

    @Test
    void moduleRegistersServiceCommandsAndUnregistersOnDisable(@TempDir Path dir) throws Exception {
        BackupManager backups = new BackupManager(dir.resolve("backups"), LOG, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, dir.resolve("logs"), LOG);
        try (YamlFileStore store = new YamlFileStore(LOG)) {
            PlayerDataRepository repo = new PlayerDataRepository(dir.resolve("players"), store, migrations, 64);
            PlatformScheduler scheduler = mock(PlatformScheduler.class);
            ServiceRegistry services = new ServiceRegistry();
            PermissionService permissions = new PermissionService();
            CommandRegistry commands = mock(CommandRegistry.class);
            GuiEngine gui = mock(GuiEngine.class);
            MessageService messages = mock(MessageService.class);
            when(messages.parse(anyString(), anyMap())).thenAnswer(inv -> Component.text((String) inv.getArgument(0)));

            ModuleContext ctx = mock(ModuleContext.class);
            when(ctx.config()).thenReturn(testYaml());
            when(ctx.dataDir()).thenReturn(dir.resolve("data"));
            when(ctx.scheduler()).thenReturn(scheduler);
            when(ctx.storage()).thenReturn(store);
            when(ctx.playerData()).thenReturn(repo);
            when(ctx.services()).thenReturn(services);
            when(ctx.permissions()).thenReturn(permissions);
            when(ctx.commands()).thenReturn(commands);
            when(ctx.gui()).thenReturn(gui);
            when(ctx.messages()).thenReturn(messages);
            when(ctx.logger()).thenReturn(LOG);

            StatsModule module = new StatsModule();
            assertEquals("stats", module.id());
            assertFalse(module.displayName().isBlank());
            assertTrue(module.validateConfig(testYaml()).isValid());

            module.onLoad(ctx);
            module.onEnable(ctx);

            StatsService service = services.find(StatsService.class).orElseThrow();
            assertEquals(3, service.achievements().size());
            verify(commands, times(3)).registerStandalone(any());
            verify(scheduler).runAsyncTimer(any(), eq(30L), eq(30L), eq(TimeUnit.SECONDS));
            verify(scheduler).runAsyncTimer(any(), eq(60L), eq(60L), eq(TimeUnit.SECONDS));

            UUID playerId = UUID.randomUUID();
            Player player = mock(Player.class);
            when(player.getUniqueId()).thenReturn(playerId);
            when(player.getName()).thenReturn("Tester");
            when(player.hasPermission("meloncore.stats.view")).thenReturn(false);

            module.openStats(player, playerId);
            verify(gui, never()).open(any(), any());
            verify(messages).send(eq(player), eq("command.no-permission"), anyMap());

            when(player.hasPermission("meloncore.stats.view")).thenReturn(true);
            module.openStats(player, playerId);
            verify(gui).open(eq(player), any());

            module.handleJoin(player);
            module.handleBlockBreak(player);
            PlayerStatsSnapshot snapshot = service.snapshot(playerId);
            assertEquals(1, snapshot.blocksBroken());

            module.onDisable();
            assertTrue(services.find(StatsService.class).isEmpty());
            store.awaitPath(repo.fileFor(playerId), 5, TimeUnit.SECONDS);
            assertEquals(1, store.loadSafe(repo.fileFor(playerId)).getLong("stats.blocks-broken"));
            verify(scheduler, atLeastOnce()).runAsync(any());
        }
    }
}
