package dev.melondev.meloncore.modules.smpworld;

import dev.melondev.meloncore.api.service.WorldRuleService;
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
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmpWorldModuleTest {

    @TempDir
    Path tempDir;

    // ---------------------------------------------------------------------
    // Config validation
    // ---------------------------------------------------------------------

    @Test
    void defaultResourceConfigIsValid() throws Exception {
        Path resource = locateDefaultConfig();
        assertNotNull(resource, "meloncore-plugin/src/main/resources/modules/smp-world.yml must exist");
        String content = Files.readString(resource);
        assertFalse(content.isBlank(), "default smp-world.yml must not be empty");

        YamlConfiguration cfg = new YamlConfiguration();
        cfg.loadFromString(content);

        ValidationResult result = new SmpWorldModule().validateConfig(cfg);
        assertTrue(result.isValid(), () -> "default config failed validation: " + result.errors());

        SmpWorldConfig parsed = SmpWorldConfig.from(cfg);
        assertEquals(60, parsed.grace().defaultMinutes());
        assertEquals(SmpWorldConfig.GraceProtection.PVP_ONLY, parsed.grace().protectionMode());
        assertEquals(SmpWorldConfig.SleepMode.SINGLE, parsed.sleep().mode());
        assertTrue(parsed.dimensions().netherEnabled());
        assertTrue(parsed.dimensions().endEnabled());
        assertFalse(parsed.dimensions().allowOpBypass());
    }

    @Test
    void validateConfigRejectsMalformedValuesAndMissingKeys() {
        YamlConfiguration malformed = validConfig();
        malformed.set("grace.default-minutes", "sixty");
        malformed.set("dimensions.nether-enabled", "yes");
        malformed.set("sleep.percentage", 150);
        malformed.set("sleep.mode", "sometimes");
        malformed.set("border.min-size", 1000.0);
        malformed.set("border.max-size", 100.0);
        malformed.set("explosions.defaults.tnt", "disabled");
        malformed.set("explosions.worlds", "not-a-section");

        ValidationResult result = new SmpWorldModule().validateConfig(malformed);
        assertFalse(result.isValid());
        assertTrue(result.errors().size() >= 6);
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("grace.default-minutes")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("dimensions.nether-enabled")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("sleep.percentage")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("sleep.mode")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("border.max-size")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("explosions.defaults.tnt")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("explosions.worlds")));

        assertFalse(new SmpWorldModule().validateConfig(new YamlConfiguration()).isValid(),
                "an empty config must be rejected as missing required keys");
        assertFalse(new SmpWorldModule().validateConfig(null).isValid());
    }

    @Test
    void validateConfigRejectsUnknownExplosionOverrideType() {
        YamlConfiguration cfg = validConfig();
        ConfigurationSection world = cfg.createSection("explosions.worlds.world");
        world.set("tnt", false);
        world.set("bogus-explosion", true);

        ValidationResult result = new SmpWorldModule().validateConfig(cfg);
        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bogus-explosion")));
    }

    @Test
    void configParsingClampsOutOfRangeBounds() {
        YamlConfiguration cfg = validConfig();
        cfg.set("grace.min-minutes", 0);
        cfg.set("grace.max-minutes", -5);
        cfg.set("grace.default-minutes", 99_999_999);
        cfg.set("border.min-size", -50.0);
        cfg.set("border.max-size", 1.0e12);
        cfg.set("border.default-from", -10.0);
        cfg.set("border.default-to", 9.0e12);
        cfg.set("sleep.percentage", 999);
        cfg.set("explosions.defaults.tnt", false);

        SmpWorldConfig parsed = SmpWorldConfig.from(cfg);
        assertEquals(1, parsed.grace().minMinutes());
        assertTrue(parsed.grace().maxMinutes() >= parsed.grace().minMinutes());
        assertTrue(parsed.grace().defaultMinutes() <= parsed.grace().maxMinutes());
        assertEquals(1.0, parsed.border().minSize());
        assertTrue(parsed.border().maxSize() <= SmpWorldConfig.MAX_BORDER_SIZE);
        assertTrue(parsed.border().defaultFrom() >= parsed.border().minSize());
        assertTrue(parsed.border().defaultTo() <= parsed.border().maxSize());
        assertEquals(100, parsed.sleep().percentage());
        assertFalse(parsed.explosions().defaults().get("tnt"));
    }

    @Test
    void invalidReloadRollsBackAndKeepsPreviousConfig() {
        YamlConfiguration initial = validConfig();
        initial.set("dimensions.nether-enabled", false);

        try (Harness harness = new Harness(tempDir, initial, new MutableClock())) {
            assertFalse(harness.module.isDimensionAllowed(World.Environment.NETHER));

            YamlConfiguration invalid = validConfig();
            invalid.set("sleep.percentage", 500);
            assertFalse(harness.module.validateConfig(invalid).isValid());

            harness.module.onReload(invalid);
            assertFalse(harness.module.isDimensionAllowed(World.Environment.NETHER),
                    "invalid reload candidate must not replace active config");
            assertEquals(50, harness.module.settings().sleep().percentage());

            YamlConfiguration valid = validConfig();
            valid.set("dimensions.nether-enabled", true);
            harness.module.onReload(valid);
            assertTrue(harness.module.isDimensionAllowed(World.Environment.NETHER));
            assertTrue(harness.services.find(WorldRuleService.class).isPresent());
        }
    }

    // ---------------------------------------------------------------------
    // Grace timer + persistence
    // ---------------------------------------------------------------------

    @Test
    void graceTimerStartCountdownAndExpiry() throws Exception {
        MutableClock clock = new MutableClock();
        try (Harness harness = new Harness(tempDir, validConfig(), clock)) {
            assertFalse(harness.module.isGracePeriodActive());
            assertEquals(0L, harness.module.graceRemainingSeconds());

            harness.module.startSmp(null, 5, 100.0, 1000.0, 30);
            assertTrue(harness.module.isGracePeriodActive());
            assertEquals(300L, harness.module.graceRemainingSeconds());
            assertTrue(harness.services.find(WorldRuleService.class).orElseThrow().isGracePeriodActive());

            clock.advanceSeconds(299);
            assertTrue(harness.module.isGracePeriodActive());
            assertEquals(1L, harness.module.graceRemainingSeconds());
            harness.module.tickGrace();

            clock.advanceSeconds(2);
            assertFalse(harness.module.isGracePeriodActive());
            assertEquals(0L, harness.module.graceRemainingSeconds());
            harness.module.tickGrace();

            Path state = statePath(tempDir);
            harness.storage.awaitPath(state, 5, TimeUnit.SECONDS);
            assertTrue(Files.exists(state), "world-state.yml must be written");
            YamlConfiguration persisted = loadYaml(state);
            assertFalse(persisted.getBoolean("grace.active"),
                    "expired grace must clear persisted active flag");
            assertEquals(0L, persisted.getLong("grace.end-epoch-ms"));
        }
    }

    @Test
    void activeGraceSurvivesRestartAndStopGraceClearsIt() throws Exception {
        MutableClock clock = new MutableClock();
        try (Harness harness = new Harness(tempDir, validConfig(), clock)) {
            harness.module.startSmp(null, 10, 100.0, 500.0, 20);
            assertTrue(harness.module.isGracePeriodActive());
            assertEquals(600L, harness.module.graceRemainingSeconds());

            harness.module.onDisable();
            harness.storage.awaitPath(statePath(tempDir), 5, TimeUnit.SECONDS);
            YamlConfiguration persisted = loadYaml(statePath(tempDir));
            assertTrue(persisted.getBoolean("grace.active"));
            assertEquals(clock.getAsLong() + 600_000L, persisted.getLong("grace.end-epoch-ms"));

            clock.advanceSeconds(60);
            harness.module.onEnable(harness.ctx);
            assertTrue(harness.module.isGracePeriodActive(), "grace must survive restart");
            assertEquals(540L, harness.module.graceRemainingSeconds());
            assertTrue(harness.services.find(WorldRuleService.class).isPresent());

            assertTrue(harness.module.stopGrace(null, "test"));
            assertFalse(harness.module.isGracePeriodActive());
            harness.storage.awaitPath(statePath(tempDir), 5, TimeUnit.SECONDS);
            assertFalse(loadYaml(statePath(tempDir)).getBoolean("grace.active"));
            assertFalse(harness.module.stopGrace(null, "test"), "stopping inactive grace must report false");
        }
    }

    // ---------------------------------------------------------------------
    // Dimension locks + explicit non-OP bypass
    // ---------------------------------------------------------------------

    @Test
    void dimensionLocksCancelPortalTransitionsAndHonorOnlyExplicitNonOpBypass() {
        YamlConfiguration cfg = validConfig();
        cfg.set("dimensions.nether-enabled", false);
        cfg.set("dimensions.end-enabled", true);
        cfg.set("dimensions.allow-op-bypass", false);

        try (Harness harness = new Harness(tempDir, cfg, new MutableClock())) {
            assertFalse(harness.module.isDimensionAllowed(World.Environment.NETHER));
            assertTrue(harness.module.isDimensionAllowed(World.Environment.THE_END));
            assertTrue(harness.module.isDimensionAllowed(World.Environment.NORMAL));

            Player regular = mock(Player.class);
            when(regular.getName()).thenReturn("Steve");
            Location netherLocation = location("world_nether", World.Environment.NETHER);
            Location endLocation = location("world_the_end", World.Environment.THE_END);

            PlayerPortalEvent portal = mock(PlayerPortalEvent.class);
            when(portal.getPlayer()).thenReturn(regular);
            when(portal.getTo()).thenReturn(netherLocation);
            when(portal.getCause()).thenReturn(PlayerTeleportEvent.TeleportCause.NETHER_PORTAL);
            harness.module.onPlayerPortal(portal);
            verify(portal).setCancelled(true);

            PlayerTeleportEvent teleport = mock(PlayerTeleportEvent.class);
            when(teleport.getPlayer()).thenReturn(regular);
            when(teleport.getTo()).thenReturn(netherLocation);
            harness.module.onPlayerTeleport(teleport);
            verify(teleport).setCancelled(true);

            // OP-like player: hasPermission true via wildcard/OP, but node was not explicitly set.
            Player op = mock(Player.class);
            when(op.getName()).thenReturn("Op");
            when(op.isPermissionSet("meloncore.world.dimension.bypass")).thenReturn(false);
            when(op.hasPermission("meloncore.world.dimension.bypass")).thenReturn(true);
            when(op.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(true);
            PlayerTeleportEvent opTeleport = mock(PlayerTeleportEvent.class);
            when(opTeleport.getPlayer()).thenReturn(op);
            when(opTeleport.getTo()).thenReturn(netherLocation);
            harness.module.onPlayerTeleport(opTeleport);
            verify(opTeleport).setCancelled(true);

            // Explicitly granted bypass is allowed (even without OP).
            Player bypass = mock(Player.class);
            when(bypass.getName()).thenReturn("Staff");
            when(bypass.isPermissionSet("meloncore.world.dimension.bypass")).thenReturn(true);
            when(bypass.hasPermission("meloncore.world.dimension.bypass")).thenReturn(true);
            when(bypass.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(false);
            when(bypass.getEffectivePermissions()).thenReturn(Set.of());
            PlayerTeleportEvent bypassTeleport = mock(PlayerTeleportEvent.class);
            when(bypassTeleport.getPlayer()).thenReturn(bypass);
            when(bypassTeleport.getTo()).thenReturn(netherLocation);
            harness.module.onPlayerTeleport(bypassTeleport);
            verify(bypassTeleport, never()).setCancelled(true);

            // Allowed destination (End enabled) is not cancelled.
            PlayerPortalEvent endPortal = mock(PlayerPortalEvent.class);
            when(endPortal.getPlayer()).thenReturn(regular);
            when(endPortal.getTo()).thenReturn(endLocation);
            harness.module.onPlayerPortal(endPortal);
            verify(endPortal, never()).setCancelled(true);
        }
    }

    // ---------------------------------------------------------------------
    // Explosion rules + terrain grief
    // ---------------------------------------------------------------------

    @Test
    void explosionRulesRespectPerWorldOverridesAndTerrainGriefToggle() {
        YamlConfiguration cfg = validConfig();
        cfg.set("explosions.defaults.end-crystal", false);
        cfg.set("explosions.defaults.bed", false);
        cfg.set("explosions.terrain-grief", false);
        ConfigurationSection nether = cfg.createSection("explosions.worlds.world_nether");
        nether.set("tnt", false);

        try (Harness harness = new Harness(tempDir, cfg, new MutableClock())) {
            assertTrue(harness.module.isExplosionAllowed("world", "tnt"));
            assertTrue(harness.module.isExplosionAllowed("world", "TNT"));
            assertFalse(harness.module.isExplosionAllowed("world", "end-crystal"));
            assertFalse(harness.module.isExplosionAllowed("world_nether", "tnt"));
            assertTrue(harness.module.isExplosionAllowed("world_nether", "tnt_minecart"));
            assertTrue(harness.module.isExplosionAllowed("world_nether", "creeper"));
            assertFalse(harness.module.isTerrainGriefAllowed());

            World netherWorld = mock(World.class);
            when(netherWorld.getName()).thenReturn("world_nether");

            Entity tnt = mock(Entity.class);
            when(tnt.getType()).thenReturn(EntityType.TNT);
            when(tnt.getWorld()).thenReturn(netherWorld);
            EntityExplodeEvent tntExplode = mock(EntityExplodeEvent.class);
            when(tntExplode.getEntity()).thenReturn(tnt);
            harness.module.onEntityExplode(tntExplode);
            verify(tntExplode).setCancelled(true);

            Entity creeper = mock(Entity.class);
            when(creeper.getType()).thenReturn(EntityType.CREEPER);
            when(creeper.getWorld()).thenReturn(netherWorld);
            EntityExplodeEvent creeperExplode = mock(EntityExplodeEvent.class);
            when(creeperExplode.getEntity()).thenReturn(creeper);
            List<Block> blocks = new ArrayList<>(List.of(mock(Block.class)));
            when(creeperExplode.blockList()).thenReturn(blocks);
            harness.module.onEntityExplode(creeperExplode);
            verify(creeperExplode, never()).setCancelled(true);
            assertTrue(blocks.isEmpty(), "terrain-grief: false must clear explosion block damage");

            Block bedBlock = mock(Block.class);
            when(bedBlock.getWorld()).thenReturn(netherWorld);
            when(bedBlock.getType()).thenReturn(Material.RED_BED);
            BlockState bedState = mock(BlockState.class);
            when(bedState.getType()).thenReturn(Material.RED_BED);
            BlockExplodeEvent bedExplode = mock(BlockExplodeEvent.class);
            when(bedExplode.getBlock()).thenReturn(bedBlock);
            when(bedExplode.getExplodedBlockState()).thenReturn(bedState);
            harness.module.onBlockExplode(bedExplode);
            verify(bedExplode).setCancelled(true);
        }
    }

    // ---------------------------------------------------------------------
    // Grace protection modes
    // ---------------------------------------------------------------------

    @Test
    void graceProtectionPvpOnlyBlocksPvpButAllowsEnvironmentDamage() {
        try (Harness harness = new Harness(tempDir, validConfig(), new MutableClock())) {
            harness.module.startSmp(null, 5, 100.0, 200.0, 0);

            Player victim = mock(Player.class);
            Player attacker = mock(Player.class);

            EntityDamageByEntityEvent pvp = mock(EntityDamageByEntityEvent.class);
            when(pvp.getEntity()).thenReturn(victim);
            when(pvp.getDamager()).thenReturn(attacker);
            harness.module.onEntityDamage(pvp);
            verify(pvp).setCancelled(true);

            EntityDamageEvent fall = mock(EntityDamageEvent.class);
            when(fall.getEntity()).thenReturn(victim);
            harness.module.onEntityDamage(fall);
            verify(fall, never()).setCancelled(true);
        }
    }

    @Test
    void graceProtectionAllBlocksEnvironmentalDamage() {
        YamlConfiguration cfg = validConfig();
        cfg.set("grace.protection-mode", "all");
        try (Harness harness = new Harness(tempDir, cfg, new MutableClock())) {
            harness.module.startSmp(null, 5, 100.0, 200.0, 0);

            Player victim = mock(Player.class);
            EntityDamageEvent fall = mock(EntityDamageEvent.class);
            when(fall.getEntity()).thenReturn(victim);
            harness.module.onEntityDamage(fall);
            verify(fall).setCancelled(true);
        }
    }

    // ---------------------------------------------------------------------
    // Villager + spawn filters
    // ---------------------------------------------------------------------

    @Test
    void villagerProtectionExceptZombiesAndSpawnFiltersRespectReasons() {
        YamlConfiguration cfg = validConfig();
        cfg.set("villagers.protection-mode", "except-zombies");
        cfg.set("spawns.block-natural-hostiles", true);
        cfg.set("spawns.block-natural-animals", true);

        try (Harness harness = new Harness(tempDir, cfg, new MutableClock())) {
            Villager villager = mock(Villager.class);
            Player player = mock(Player.class);

            EntityDamageByEntityEvent playerHit = mock(EntityDamageByEntityEvent.class);
            when(playerHit.getEntity()).thenReturn(villager);
            when(playerHit.getDamager()).thenReturn(player);
            harness.module.onVillagerDamage(playerHit);
            verify(playerHit).setCancelled(true);

            EntityDamageByEntityEvent zombieHit = mock(EntityDamageByEntityEvent.class);
            when(zombieHit.getEntity()).thenReturn(villager);
            when(zombieHit.getDamager()).thenReturn(mock(Zombie.class));
            harness.module.onVillagerDamage(zombieHit);
            verify(zombieHit, never()).setCancelled(true);

            Enemy hostile = mock(Enemy.class);
            CreatureSpawnEvent naturalHostile = mock(CreatureSpawnEvent.class);
            when(naturalHostile.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.NATURAL);
            when(naturalHostile.getEntity()).thenReturn(hostile);
            harness.module.onCreatureSpawn(naturalHostile);
            verify(naturalHostile).setCancelled(true);

            CreatureSpawnEvent eggHostile = mock(CreatureSpawnEvent.class);
            when(eggHostile.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.SPAWNER_EGG);
            when(eggHostile.getEntity()).thenReturn(hostile);
            harness.module.onCreatureSpawn(eggHostile);
            verify(eggHostile, never()).setCancelled(true);

            Animals animal = mock(Animals.class);
            CreatureSpawnEvent breedingAnimal = mock(CreatureSpawnEvent.class);
            when(breedingAnimal.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.BREEDING);
            when(breedingAnimal.getEntity()).thenReturn(animal);
            harness.module.onCreatureSpawn(breedingAnimal);
            verify(breedingAnimal, never()).setCancelled(true);

            CreatureSpawnEvent naturalAnimal = mock(CreatureSpawnEvent.class);
            when(naturalAnimal.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.NATURAL);
            when(naturalAnimal.getEntity()).thenReturn(animal);
            harness.module.onCreatureSpawn(naturalAnimal);
            verify(naturalAnimal).setCancelled(true);
        }
    }

    // ---------------------------------------------------------------------
    // Test utilities
    // ---------------------------------------------------------------------

    private static YamlConfiguration validConfig() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("schema-version", 1);
        cfg.set("enabled", true);

        cfg.set("grace.default-minutes", 60);
        cfg.set("grace.min-minutes", 1);
        cfg.set("grace.max-minutes", 10080);
        cfg.set("grace.protection-mode", "pvp-only");
        cfg.set("grace.announce-at-seconds", List.of(300, 60, 30, 10, 5, 4, 3, 2, 1));

        cfg.set("border.world-name", "world");
        cfg.set("border.default-from", 200.0);
        cfg.set("border.default-to", 2000.0);
        cfg.set("border.default-expand-seconds", 300);
        cfg.set("border.min-size", 1.0);
        cfg.set("border.max-size", 59999968.0);
        cfg.set("border.step", 250.0);
        cfg.set("border.reset-size", 2000.0);

        cfg.set("dimensions.nether-enabled", true);
        cfg.set("dimensions.end-enabled", true);
        cfg.set("dimensions.allow-op-bypass", false);

        cfg.set("explosions.terrain-grief", true);
        cfg.set("explosions.defaults.end-crystal", true);
        cfg.set("explosions.defaults.respawn-anchor", true);
        cfg.set("explosions.defaults.bed", true);
        cfg.set("explosions.defaults.tnt-minecart", true);
        cfg.set("explosions.defaults.tnt", true);
        cfg.set("explosions.defaults.creeper", true);
        cfg.createSection("explosions.worlds");

        cfg.set("sleep.enabled", true);
        cfg.set("sleep.mode", "single");
        cfg.set("sleep.percentage", 50);

        cfg.set("villagers.protection-mode", "off");
        cfg.set("villagers.instant-restock", false);

        cfg.set("spawns.block-natural-hostiles", false);
        cfg.set("spawns.block-natural-animals", false);
        return cfg;
    }

    private static Path locateDefaultConfig() {
        List<Path> candidates = List.of(
                Path.of("..", "meloncore-plugin", "src", "main", "resources", "modules", "smp-world.yml"),
                Path.of("meloncore-plugin", "src", "main", "resources", "modules", "smp-world.yml")
        );
        for (Path candidate : candidates) {
            Path normalized = candidate.normalize();
            if (Files.isRegularFile(normalized)) {
                return normalized;
            }
        }
        return null;
    }

    private static Location location(String worldName, World.Environment environment) {
        World world = mock(World.class);
        when(world.getName()).thenReturn(worldName);
        when(world.getEnvironment()).thenReturn(environment);
        return new Location(world, 0.0, 64.0, 0.0);
    }

    private static Path statePath(Path root) {
        return root.resolve("data").resolve("world-state.yml");
    }

    private static YamlConfiguration loadYaml(Path path) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(Files.readString(path));
        return yaml;
    }

    private static final class MutableClock implements LongSupplier {
        private long now = 1_700_000_000_000L;

        void advanceSeconds(long seconds) {
            now += seconds * 1000L;
        }

        @Override
        public long getAsLong() {
            return now;
        }
    }

    private static final class Harness implements AutoCloseable {
        final MutableClock clock;
        final YamlFileStore storage;
        final PlatformScheduler scheduler;
        final ModuleContext ctx;
        final ServiceRegistry services;
        final SmpWorldModule module;
        final List<Runnable> timerTicks = new ArrayList<>();

        Harness(Path root, YamlConfiguration config, MutableClock clock) {
            this.clock = clock;
            Logger logger = Logger.getLogger("SmpWorldModuleTest");
            this.storage = new YamlFileStore(logger);
            this.scheduler = mock(PlatformScheduler.class);
            stubScheduler();

            ConfigManager configManager = mock(ConfigManager.class);
            when(configManager.moduleConfig("smp-world")).thenReturn(config);
            when(configManager.isModuleEnabled("smp-world")).thenReturn(true);
            when(configManager.updateModuleSetting(anyString(), anyString(), any())).thenReturn(ValidationResult.ok());

            this.services = new ServiceRegistry();
            this.ctx = new ModuleContext(
                    "smp-world",
                    null,
                    root,
                    scheduler,
                    storage,
                    mock(PlayerDataRepository.class),
                    mock(BackupManager.class),
                    mock(MigrationRegistry.class),
                    configManager,
                    mock(MessageService.class),
                    new PermissionService(),
                    mock(CommandRegistry.class),
                    new CooldownTracker(),
                    mock(GuiEngine.class),
                    mock(AuditLogService.class),
                    services,
                    logger
            );
            this.module = new SmpWorldModule(clock);
            this.module.onEnable(ctx);
        }

        private void stubScheduler() {
            when(scheduler.runGlobal(any(Runnable.class))).thenAnswer(invocation -> {
                ((Runnable) invocation.getArgument(0)).run();
                return ScheduledHandle.NOOP;
            });
            when(scheduler.runGlobalDelayed(any(Runnable.class), anyLong())).thenAnswer(invocation -> {
                ((Runnable) invocation.getArgument(0)).run();
                return ScheduledHandle.NOOP;
            });
            when(scheduler.runGlobalTimer(any(Runnable.class), anyLong(), anyLong())).thenAnswer(invocation -> {
                Runnable task = invocation.getArgument(0);
                timerTicks.add(task);
                AtomicBoolean cancelled = new AtomicBoolean(false);
                return new ScheduledHandle() {
                    @Override
                    public void cancel() {
                        cancelled.set(true);
                    }

                    @Override
                    public boolean isCancelled() {
                        return cancelled.get();
                    }
                };
            });
            when(scheduler.runEntity(any(Entity.class), any(Runnable.class))).thenAnswer(invocation -> {
                ((Runnable) invocation.getArgument(1)).run();
                return ScheduledHandle.NOOP;
            });
            when(scheduler.runEntity(any(Entity.class), any(Runnable.class), any(Runnable.class)))
                    .thenAnswer(invocation -> {
                        ((Runnable) invocation.getArgument(1)).run();
                        return ScheduledHandle.NOOP;
                    });
            when(scheduler.teleportAsync(any(Entity.class), any(Location.class)))
                    .thenReturn(CompletableFuture.completedFuture(true));
        }

        @Override
        public void close() {
            try {
                module.onDisable();
            } finally {
                storage.close();
            }
        }
    }
}
