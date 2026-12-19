package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.WarpRecord;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static dev.melondev.meloncore.modules.teleport.TpaRequestRegistry.CreateResult.ALREADY_PENDING;
import static dev.melondev.meloncore.modules.teleport.TpaRequestRegistry.CreateResult.CREATED;
import static dev.melondev.meloncore.modules.teleport.TpaRequestRegistry.CreateResult.SELF;
import static dev.melondev.meloncore.modules.teleport.TpaRequestRegistry.CreateResult.TARGET_DISABLED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TeleportModuleTest {

    private static final Logger LOG = Logger.getLogger("teleport-test");

    @TempDir
    Path tempDir;

    private YamlFileStore store;

    @BeforeEach
    void setUp() {
        store = new YamlFileStore(LOG);
    }

    @AfterEach
    void tearDown() {
        if (store != null) {
            store.close();
        }
    }

    // ------------------------------------------------------------------
    // Homes: persistence, limits, validation
    // ------------------------------------------------------------------

    @Test
    void homesEnforceLimitsValidationAndPersistAcrossReload() throws Exception {
        TeleportConfig config = TeleportConfig.from(parse("""
                homes:
                  max: 2
                  blocked-worlds:
                    - blocked_world
                """));
        PlayerDataRepository repo = newPlayerData();
        TeleportManager manager = newManager(config, repo);
        UUID owner = UUID.randomUUID();

        World world = world("world");
        World blocked = world("blocked_world");
        Location first = new Location(world, 12.5, 70.0, -4.25, 90.0f, 15.0f);

        assertEquals(PlayerHomeStore.SetResult.SUCCESS, manager.trySetHome(owner, "Base", first, false));
        assertTrue(manager.home(owner, "BASE").isPresent(), "Home lookup must be case-insensitive");
        HomeRecord stored = manager.home(owner, "base").orElseThrow();
        assertEquals("base", stored.name());
        assertEquals("world", stored.worldName());
        assertEquals(12.5, stored.x());
        assertEquals(70.0, stored.y());
        assertEquals(-4.25, stored.z());
        assertEquals(90.0f, stored.yaw());
        assertEquals(15.0f, stored.pitch());

        assertEquals(PlayerHomeStore.SetResult.SUCCESS, manager.trySetHome(owner, "second", first, false));
        assertEquals(PlayerHomeStore.SetResult.LIMIT_REACHED, manager.trySetHome(owner, "third", first, false));
        assertEquals(2, manager.homes(owner).size());

        // Overwriting an existing home is allowed even at the limit.
        Location moved = new Location(world, 1.5, 64.0, 2.5, 0.0f, 0.0f);
        assertEquals(PlayerHomeStore.SetResult.SUCCESS, manager.trySetHome(owner, "base", moved, false));
        assertEquals(1.5, manager.home(owner, "base").orElseThrow().x());

        // Invalid names and blocked worlds are rejected.
        assertEquals(PlayerHomeStore.SetResult.INVALID_NAME, manager.trySetHome(owner, "bad name", first, false));
        assertEquals(PlayerHomeStore.SetResult.INVALID_NAME, manager.trySetHome(owner, "a".repeat(25), first, false));
        assertEquals(PlayerHomeStore.SetResult.INVALID_NAME, manager.trySetHome(owner, "../escape", first, false));
        assertEquals(PlayerHomeStore.SetResult.INVALID_NAME, manager.trySetHome(owner, "", first, false));
        assertEquals(PlayerHomeStore.SetResult.INVALID_NAME, manager.trySetHome(owner, "ünïcode", first, false));
        assertEquals(PlayerHomeStore.SetResult.BLOCKED_WORLD, manager.trySetHome(
                owner, "blocked", new Location(blocked, 0, 64, 0), false));
        assertEquals(PlayerHomeStore.SetResult.INVALID_LOCATION, manager.trySetHome(owner, "null", null, false));

        // Explicit unlimited bypass still validates name/world but ignores the count limit.
        assertEquals(PlayerHomeStore.SetResult.SUCCESS, manager.trySetHome(owner, "third", first, true));
        assertEquals(PlayerHomeStore.SetResult.BLOCKED_WORLD, manager.trySetHome(
                owner, "blocked_bypass", new Location(blocked, 0, 64, 0), true),
                "Blocked worlds apply even with unlimited limit bypass");
        assertEquals(PlayerHomeStore.SetResult.INVALID_NAME, manager.trySetHome(owner, "third!", first, true));

        // Service-level setHome enforces the limit.
        assertFalse(manager.setHome(owner, "fourth", first), "Service setHome must enforce configured limit");
        assertTrue(manager.deleteHome(owner, "THIRD"));
        assertFalse(manager.deleteHome(owner, "third"));
        assertEquals(PlayerHomeStore.SetResult.SUCCESS, manager.trySetHome(owner, "second", first, false));

        // Persist and reload from disk with a fresh repository + manager.
        repo.saveAndEvict(owner).get(5, TimeUnit.SECONDS);
        TeleportManager reloaded = newManager(config, newPlayerData());
        assertEquals(2, reloaded.homes(owner).size());
        assertTrue(reloaded.home(owner, "base").isPresent());
        assertTrue(reloaded.home(owner, "second").isPresent());
        assertTrue(reloaded.home(owner, "third").isEmpty());
        assertEquals(1.5, reloaded.home(owner, "base").orElseThrow().x());

        // deleteHome persists too.
        assertTrue(reloaded.deleteHome(owner, "base"));
        assertTrue(store.flushAll(5, TimeUnit.SECONDS));
        TeleportManager reloadedAgain = newManager(config, newPlayerData());
        assertTrue(reloadedAgain.home(owner, "base").isEmpty());
        assertTrue(reloadedAgain.home(owner, "second").isPresent());
    }

    // ------------------------------------------------------------------
    // TPA: expiry, duplicate/self protection, toggle, quit cleanup
    // ------------------------------------------------------------------

    @Test
    void tpaRequestsExpireRespectToggleAndCleanUpOnQuit() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-18T12:00:00Z"));
        TpaRequestRegistry registry = new TpaRequestRegistry(clock);
        registry.setExpirySeconds(60);

        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        UUID carol = UUID.randomUUID();

        assertEquals(SELF, registry.create(bob, bob, TpaRequestRegistry.RequestType.TO_TARGET));
        assertEquals(CREATED, registry.create(alice, bob, TpaRequestRegistry.RequestType.TO_TARGET));
        assertEquals(ALREADY_PENDING, registry.create(alice, bob, TpaRequestRegistry.RequestType.HERE));
        assertTrue(registry.findIncoming(bob, alice).isPresent());

        clock.advance(Duration.ofSeconds(59));
        assertTrue(registry.findIncoming(bob, alice).isPresent(), "Request must remain valid before expiry");
        clock.advance(Duration.ofSeconds(1));
        assertTrue(registry.findIncoming(bob, alice).isEmpty(), "Request must expire at expiresAt");
        assertTrue(registry.latestIncoming(bob).isEmpty());

        assertEquals(CREATED, registry.create(alice, bob, TpaRequestRegistry.RequestType.HERE));
        clock.advance(Duration.ofMillis(1));
        assertEquals(CREATED, registry.create(carol, bob, TpaRequestRegistry.RequestType.TO_TARGET));
        assertEquals(2, registry.incoming(bob).size());
        assertEquals(carol, registry.latestIncoming(bob).orElseThrow().sender());

        // Toggle off blocks new requests and clearIncoming drops pending ones.
        assertTrue(registry.toggleTpa(bob));
        assertTrue(registry.isTpaDisabled(bob));
        registry.clearIncoming(bob);
        assertEquals(TARGET_DISABLED, registry.create(alice, bob, TpaRequestRegistry.RequestType.TO_TARGET));
        assertFalse(registry.toggleTpa(bob));
        assertFalse(registry.isTpaDisabled(bob));
        assertEquals(CREATED, registry.create(alice, bob, TpaRequestRegistry.RequestType.TO_TARGET));

        // Quit cleanup removes requests addressed to and sent by the player.
        assertEquals(CREATED, registry.create(bob, alice, TpaRequestRegistry.RequestType.TO_TARGET));
        registry.removeAllFor(bob);
        assertTrue(registry.incoming(bob).isEmpty());
        assertTrue(registry.incoming(alice).isEmpty());

        // Toggle preference is also cleared on quit.
        assertTrue(registry.toggleTpa(carol));
        assertTrue(registry.isTpaDisabled(carol));
        registry.removeAllFor(carol);
        assertFalse(registry.isTpaDisabled(carol));
    }

    // ------------------------------------------------------------------
    // Safe-block predicate & RTP candidate bounds
    // ------------------------------------------------------------------

    @Test
    void safeBlockPredicateRejectsHazardsAndSuffocation() {
        assertTrue(RtpSafety.isSafeSpot(Material.GRASS_BLOCK, Material.AIR, Material.AIR));
        assertTrue(RtpSafety.isSafeSpot(Material.STONE, Material.SHORT_GRASS, Material.AIR));
        assertTrue(RtpSafety.isSafeGround(Material.DIRT));
        assertTrue(RtpSafety.isSafeBody(Material.AIR));
        assertTrue(RtpSafety.isSafeBody(Material.SHORT_GRASS));

        assertFalse(RtpSafety.isSafeSpot(Material.AIR, Material.AIR, Material.AIR), "Void column must be unsafe");
        assertFalse(RtpSafety.isSafeSpot(Material.WATER, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.LAVA, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.MAGMA_BLOCK, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.POWDER_SNOW, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.CACTUS, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.CAMPFIRE, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.OAK_LEAVES, Material.AIR, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.STONE, Material.STONE, Material.AIR), "Feet suffocation");
        assertFalse(RtpSafety.isSafeSpot(Material.STONE, Material.AIR, Material.STONE), "Head suffocation");
        assertFalse(RtpSafety.isSafeSpot(Material.STONE, Material.WATER, Material.AIR));
        assertFalse(RtpSafety.isSafeSpot(Material.STONE, Material.AIR, Material.LAVA));
        assertFalse(RtpSafety.isSafeGround(Material.AIR));
        assertFalse(RtpSafety.isSafeGround(Material.WATER));
        assertFalse(RtpSafety.isSafeBody(Material.STONE));

        Random random = new Random(42L);
        for (int i = 0; i < 100; i++) {
            RtpSafety.Candidate candidate = RtpSafety.pickCandidate(random, 100, -50, 250, 500);
            double distance = Math.hypot(candidate.x() - 100, candidate.z() + 50);
            assertTrue(distance >= 248.5 && distance <= 501.5,
                    "Candidate must stay within radius bounds, was " + distance);
        }
    }

    // ------------------------------------------------------------------
    // Warps: persistence and validation
    // ------------------------------------------------------------------

    @Test
    void warpsPersistAndValidateIdentifiers() throws Exception {
        TeleportManager manager = newManager(TeleportConfig.defaults(), newPlayerData());
        World world = world("world");
        Location market = new Location(world, 10.25, 64.0, 20.5, 45.0f, 5.0f);

        assertTrue(manager.setWarp("Market", market, "meloncore.warp.market", "EMERALD"));
        assertTrue(manager.setWarp("spawny", new Location(world, 1.0, 2.0, 3.0), "", ""));
        assertFalse(manager.setWarp("bad name", market, "", ""));
        assertFalse(manager.setWarp("warp2", market, "bad permission!", ""));
        assertFalse(manager.setWarp("warp3", market, "", "not a material"));
        assertFalse(manager.setWarp("warp4", new Location(null, 0, 64, 0), "", ""));
        assertEquals(2, manager.warps().size());

        WarpRecord stored = manager.warp("MARKET").orElseThrow();
        assertEquals("market", stored.name());
        assertEquals("world", stored.worldName());
        assertEquals(10.25, stored.x());
        assertEquals(64.0, stored.y());
        assertEquals(20.5, stored.z());
        assertEquals(45.0f, stored.yaw());
        assertEquals(5.0f, stored.pitch());
        assertEquals("meloncore.warp.market", stored.permission());
        assertEquals("EMERALD", stored.iconMaterial());
        assertEquals("ENDER_PEARL", manager.warp("spawny").orElseThrow().iconMaterial());

        assertTrue(store.flushAll(5, TimeUnit.SECONDS));
        TeleportManager reloaded = newManager(TeleportConfig.defaults(), newPlayerData());
        assertEquals(2, reloaded.warps().size());
        WarpRecord persisted = reloaded.warp("market").orElseThrow();
        assertEquals("meloncore.warp.market", persisted.permission());
        assertEquals(10.25, persisted.x());
        assertNotNull(persisted.createdAt());

        assertTrue(reloaded.deleteWarp("MARKET"));
        assertFalse(reloaded.deleteWarp("market"));
        assertTrue(store.flushAll(5, TimeUnit.SECONDS));
        TeleportManager reloadedAgain = newManager(TeleportConfig.defaults(), newPlayerData());
        assertTrue(reloadedAgain.warp("market").isEmpty());
        assertTrue(reloadedAgain.warp("spawny").isPresent());
    }

    // ------------------------------------------------------------------
    // Spawn persistence
    // ------------------------------------------------------------------

    @Test
    void spawnPersistsAcrossReload() throws Exception {
        TeleportManager manager = newManager(TeleportConfig.defaults(), newPlayerData());
        World world = world("world");
        Location spawn = new Location(world, 5.5, 80.0, -9.5, 120.0f, -10.0f);

        assertTrue(manager.setSpawn(spawn));
        assertFalse(manager.setSpawn(new Location(null, 0.0, 64.0, 0.0)));
        assertTrue(store.flushAll(5, TimeUnit.SECONDS));

        SpawnStore reloaded = new SpawnStore(store, tempDir.resolve("data/spawn.yml"));
        SpawnStore.SpawnPoint point = reloaded.point().orElseThrow();
        assertEquals("world", point.worldName());
        assertEquals(5.5, point.x());
        assertEquals(80.0, point.y());
        assertEquals(-9.5, point.z());
        assertEquals(120.0f, point.yaw());
        assertEquals(-10.0f, point.pitch());
    }

    // ------------------------------------------------------------------
    // Back-location tracker: bounded storage and conditional consume
    // ------------------------------------------------------------------

    @Test
    void backTrackerIsBoundedAndConsumesByMatch() {
        BackLocationTracker tracker = new BackLocationTracker(2);
        World world = world("world");
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        Location a = new Location(world, 1, 2, 3);
        Location b = new Location(world, 4, 5, 6);
        Location c = new Location(world, 7, 8, 9);

        tracker.record(first, a);
        tracker.record(second, b);
        assertEquals(2, tracker.size());
        tracker.record(third, c);
        assertEquals(2, tracker.size());
        assertTrue(tracker.peek(first).isEmpty(), "Oldest entry must be evicted at capacity");
        assertTrue(tracker.peek(second).isPresent());
        assertTrue(tracker.peek(third).isPresent());

        assertFalse(tracker.consumeIfMatches(third, new Location(world, 7, 8, 10)));
        assertTrue(tracker.peek(third).isPresent(), "Mismatched location must not consume back entry");
        assertTrue(tracker.consumeIfMatches(third, new Location(world, 7, 8, 9)));
        assertTrue(tracker.peek(third).isEmpty());
        tracker.record(third, c);
        assertFalse(tracker.consumeIfMatches(third, b));
        assertTrue(tracker.peek(third).isPresent());
        assertTrue(tracker.consumeIfMatches(third, c));
        assertTrue(tracker.peek(third).isEmpty());
        tracker.clearAll();
        assertEquals(0, tracker.size());
    }

    // ------------------------------------------------------------------
    // Config validation & defensive clamping
    // ------------------------------------------------------------------

    @Test
    void configValidationAcceptsDefaultsAndRejectsMalformedValues() throws Exception {
        String defaults = """
                schema-version: 1
                enabled: true
                homes:
                  max: 3
                  blocked-worlds:
                    - world_the_end
                tpa:
                  expiry-seconds: 60
                teleport:
                  warmup-seconds: 3
                  cancel-move-distance: 0.3
                  block-in-combat: true
                rtp:
                  worlds:
                    - world
                  min-radius: 250
                  max-radius: 2500
                  cooldown-seconds: 30
                  max-attempts: 32
                spawn:
                  respawn-at-spawn: false
                """;
        TeleportModule module = new TeleportModule();
        assertEquals("teleport", module.id());

        ValidationResult valid = module.validateConfig(parse(defaults));
        assertTrue(valid.isValid(), () -> "Expected valid config, got: " + valid.errors());
        TeleportConfig config = TeleportConfig.from(parse(defaults));
        assertEquals(3, config.maxHomes());
        assertEquals(Set.of("world_the_end"), config.blockedHomeWorlds());
        assertEquals(60, config.tpaExpirySeconds());
        assertEquals(3, config.warmupSeconds());
        assertEquals(0.3, config.warmupCancelMoveDistance());
        assertTrue(config.blockInCombat());
        assertEquals(Set.of("world"), config.rtpWorlds());
        assertEquals(250, config.rtpMinRadius());
        assertEquals(2500, config.rtpMaxRadius());
        assertEquals(30, config.rtpCooldownSeconds());
        assertEquals(32, config.rtpMaxAttempts());
        assertFalse(config.respawnAtSpawn());

        // Missing keys fall back to defaults and remain valid.
        ValidationResult empty = module.validateConfig(new YamlConfiguration());
        assertTrue(empty.isValid(), () -> "Expected empty config to be valid, got: " + empty.errors());
        TeleportConfig defaultsConfig = TeleportConfig.from(new YamlConfiguration());
        assertEquals(TeleportConfig.DEFAULT_MAX_HOMES, defaultsConfig.maxHomes());
        assertEquals(TeleportConfig.DEFAULT_TPA_EXPIRY_SECONDS, defaultsConfig.tpaExpirySeconds());

        // Wrong types and wrong shapes.
        ValidationResult badTypes = module.validateConfig(parse("""
                homes:
                  max: three
                  blocked-worlds: not-a-list
                tpa:
                  expiry-seconds: "60"
                teleport:
                  warmup-seconds: 3.5
                  cancel-move-distance: fast
                  block-in-combat: sometimes
                rtp:
                  worlds: world
                  max-attempts: many
                spawn:
                  respawn-at-spawn: "true"
                """));
        assertFalse(badTypes.isValid());
        assertTrue(badTypes.errors().size() >= 8, () -> "Expected multiple errors, got: " + badTypes.errors());

        // Scalar section replacement is rejected.
        ValidationResult scalarSection = module.validateConfig(parse("homes: 5\nrtp: disabled\n"));
        assertFalse(scalarSection.isValid());
        assertTrue(scalarSection.errors().size() >= 2);

        // Out-of-range values are rejected.
        ValidationResult range = module.validateConfig(parse("""
                homes:
                  max: 0
                tpa:
                  expiry-seconds: 99999
                teleport:
                  warmup-seconds: -1
                  cancel-move-distance: 50
                rtp:
                  min-radius: 500
                  max-radius: 100
                  cooldown-seconds: -5
                  max-attempts: 0
                """));
        assertFalse(range.isValid());
        assertTrue(range.errors().size() >= 7, () -> "Expected range errors, got: " + range.errors());
        assertTrue(range.errors().stream().anyMatch(error -> error.contains("rtp.max-radius")));

        // Runtime parser clamps every invalid value defensively.
        TeleportConfig clamped = TeleportConfig.from(parse("""
                homes:
                  max: 0
                tpa:
                  expiry-seconds: 99999
                teleport:
                  warmup-seconds: 999
                  cancel-move-distance: -5
                  block-in-combat: nope
                rtp:
                  min-radius: 30000
                  max-radius: 50
                  cooldown-seconds: 999999999
                  max-attempts: 0
                spawn:
                  respawn-at-spawn: nope
                """));
        assertEquals(1, clamped.maxHomes());
        assertEquals(3600, clamped.tpaExpirySeconds());
        assertEquals(60, clamped.warmupSeconds());
        assertEquals(0.05, clamped.warmupCancelMoveDistance());
        assertTrue(clamped.blockInCombat());
        assertTrue(clamped.rtpMaxRadius() > clamped.rtpMinRadius());
        assertEquals(86400, clamped.rtpCooldownSeconds());
        assertEquals(1, clamped.rtpMaxAttempts());
        assertFalse(clamped.respawnAtSpawn());

        // World filters.
        TeleportConfig worlds = TeleportConfig.from(parse("""
                homes:
                  blocked-worlds:
                    - World_Nether
                rtp:
                  worlds:
                    - '*'
                """));
        assertTrue(worlds.isWorldBlocked("world_nether"));
        assertFalse(worlds.isWorldBlocked("world"));
        assertTrue(worlds.isRtpWorldAllowed("anything"));
        TeleportConfig restricted = TeleportConfig.from(parse("""
                rtp:
                  worlds:
                    - Survival
                """));
        assertTrue(restricted.isRtpWorldAllowed("survival"));
        assertFalse(restricted.isRtpWorldAllowed("creative"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private PlayerDataRepository newPlayerData() {
        BackupManager backups = new BackupManager(tempDir, LOG, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), LOG);
        return new PlayerDataRepository(tempDir.resolve("players"), store, migrations, 64);
    }

    private TeleportManager newManager(TeleportConfig config, PlayerDataRepository repo) {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        return new TeleportManager(
                repo,
                store,
                tempDir.resolve("data"),
                scheduler,
                event -> true,
                config
        );
    }

    private static World world(String name) {
        World world = mock(World.class);
        when(world.getName()).thenReturn(name);
        return world;
    }

    private static YamlConfiguration parse(String yaml) throws Exception {
        YamlConfiguration configuration = new YamlConfiguration();
        configuration.loadFromString(yaml);
        return configuration;
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant start) {
            this.now = start;
        }

        private void advance(Duration duration) {
            this.now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
