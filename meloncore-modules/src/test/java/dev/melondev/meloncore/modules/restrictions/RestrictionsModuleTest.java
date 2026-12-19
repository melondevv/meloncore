package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.api.service.RestrictionService;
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
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RestrictionsModuleTest {

    private static YamlConfiguration yaml(String text) {
        YamlConfiguration configuration = new YamlConfiguration();
        try {
            configuration.loadFromString(text);
        } catch (InvalidConfigurationException ex) {
            throw new IllegalArgumentException(ex);
        }
        return configuration;
    }

    private static final class Harness {
        final RestrictionsModule module;
        final ModuleContext context;
        final PermissionService permissions;
        final ServiceRegistry services;
        final CommandRegistry commands;
        final AuditLogService auditLog;
        final ConfigManager configManager;

        Harness(RestrictionsModule module, ModuleContext context, PermissionService permissions,
                ServiceRegistry services, CommandRegistry commands, AuditLogService auditLog,
                ConfigManager configManager) {
            this.module = module;
            this.context = context;
            this.permissions = permissions;
            this.services = services;
            this.commands = commands;
            this.auditLog = auditLog;
            this.configManager = configManager;
        }
    }

    private static Harness enable(Path tempDir, String yamlText, AtomicLong clock) {
        YamlConfiguration configuration = yaml(yamlText);
        PermissionService permissions = new PermissionService();
        ServiceRegistry services = new ServiceRegistry();
        CommandRegistry commands = mock(CommandRegistry.class);
        AuditLogService auditLog = mock(AuditLogService.class);
        ConfigManager configManager = mock(ConfigManager.class);
        when(configManager.moduleConfig(RestrictionsModule.ID)).thenReturn(configuration);

        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        ScheduledHandle handle = mock(ScheduledHandle.class);
        when(scheduler.runGlobalTimer(any(Runnable.class), anyLong(), anyLong())).thenReturn(handle);

        ModuleContext context = new ModuleContext(
                RestrictionsModule.ID,
                null,
                tempDir,
                scheduler,
                mock(YamlFileStore.class),
                mock(PlayerDataRepository.class),
                mock(BackupManager.class),
                mock(MigrationRegistry.class),
                configManager,
                mock(MessageService.class),
                permissions,
                commands,
                new CooldownTracker(),
                mock(GuiEngine.class),
                auditLog,
                services,
                Logger.getLogger("restrictions-test")
        );
        RestrictionsModule module = new RestrictionsModule(clock != null ? clock::get : System::currentTimeMillis);
        module.onEnable(context);
        return new Harness(module, context, permissions, services, commands, auditLog, configManager);
    }

    private static Harness enable(Path tempDir, String yamlText) {
        return enable(tempDir, yamlText, null);
    }

    private static ItemStack stack(Material material, int amount) {
        ItemStack stack = mock(ItemStack.class);
        when(stack.getType()).thenReturn(material);
        when(stack.getAmount()).thenReturn(amount);
        when(stack.getEnchantments()).thenReturn(Map.of());
        return stack;
    }

    @Test
    void itemBansRespectConfigAndExposeService(@TempDir Path tempDir) {
        String yaml = """
                enabled: true
                item-policy:
                  enabled: true
                  ban-action: DROP
                  banned-items:
                    - bedrock
                    - barrier
                """;
        Harness harness = enable(tempDir, yaml);

        assertTrue(harness.module.isItemBanned(Material.BEDROCK));
        assertTrue(harness.module.isItemBanned(Material.BARRIER));
        assertFalse(harness.module.isItemBanned(Material.STONE));

        RestrictionService registered = harness.services.require(RestrictionService.class);
        assertTrue(registered.isItemBanned(Material.BEDROCK));
        assertEquals(RestrictionsConfig.BanAction.DROP, harness.module.config().itemPolicy().banAction());

        harness.module.onDisable();
        assertTrue(harness.services.find(RestrictionService.class).isEmpty());
    }

    @Test
    void itemPolicyDisabledDisablesBansAndLimits(@TempDir Path tempDir) {
        String yaml = """
                enabled: true
                item-policy:
                  enabled: false
                  banned-items:
                    - bedrock
                  limits:
                    ENDER_PEARL: 16
                """;
        Harness harness = enable(tempDir, yaml);
        assertFalse(harness.module.isItemBanned(Material.BEDROCK));
        assertTrue(harness.module.itemLimit(Material.ENDER_PEARL).isEmpty());
    }

    @Test
    void amountLimitsCountStorageArmorAndOffhandAndClampStacks(@TempDir Path tempDir) {
        String yaml = """
                enabled: true
                item-policy:
                  enabled: true
                  limits:
                    ENDER_PEARL: 16
                    GOLDEN_APPLE: 8
                """;
        Harness harness = enable(tempDir, yaml);
        RestrictionsEngine engine = harness.module.engine();

        assertEquals(OptionalInt.of(16), engine.itemLimit(Material.ENDER_PEARL));
        assertEquals(OptionalInt.of(8), engine.itemLimit(Material.GOLDEN_APPLE));
        assertTrue(engine.itemLimit(Material.STONE).isEmpty());

        ItemStack storageA = stack(Material.ENDER_PEARL, 10);
        ItemStack storageB = stack(Material.ENDER_PEARL, 4);
        ItemStack storageOther = stack(Material.STONE, 64);
        ItemStack armor = stack(Material.ENDER_PEARL, 2);
        ItemStack offhand = stack(Material.ENDER_PEARL, 3);

        int total = engine.countMaterial(
                Material.ENDER_PEARL,
                java.util.List.of(storageA, storageOther, storageB),
                java.util.List.of(armor),
                offhand
        );
        assertEquals(19, total);
        assertEquals(3, engine.excessForTotal(Material.ENDER_PEARL, total));
        assertEquals(8, engine.maxAllowedAmount(Material.GOLDEN_APPLE, 64));
        assertEquals(64, engine.maxAllowedAmount(Material.STONE, 64));

        ItemStack overstack = stack(Material.ENDER_PEARL, 20);
        assertTrue(harness.module.sanitizeStack(overstack));
        verify(overstack).setAmount(16);

        ItemStack legal = stack(Material.ENDER_PEARL, 16);
        assertFalse(harness.module.sanitizeStack(legal));
    }

    @Test
    void enchantmentBansAndCapsClampIncludingOffhand(@TempDir Path tempDir) {
        String yaml = """
                enabled: true
                enchantments:
                  enabled: true
                  banned:
                    - vanishing_curse
                  max-levels:
                    sharpness: 5
                """;
        Harness harness = enable(tempDir, yaml);
        RestrictionsEngine engine = harness.module.engine();

        assertTrue(engine.isEnchantmentKeyBanned("minecraft:vanishing_curse"));
        assertFalse(engine.isEnchantmentKeyBanned("minecraft:sharpness"));
        assertEquals(OptionalInt.of(5), engine.enchantmentKeyLimit("minecraft:sharpness"));
        assertTrue(engine.enchantmentKeyLimit("minecraft:fire_aspect").isEmpty());

        assertEquals(5, engine.clampEnchantmentKeyLevel("minecraft:sharpness", 10));
        assertEquals(0, engine.clampEnchantmentKeyLevel("minecraft:vanishing_curse", 3));
        assertEquals(2, engine.clampEnchantmentKeyLevel("minecraft:fire_aspect", 2));

        Map<String, Integer> sanitized = engine.sanitizeEnchantmentKeys(Map.of(
                "minecraft:sharpness", 10,
                "minecraft:vanishing_curse", 3
        ));
        assertEquals(1, sanitized.size());
        assertEquals(5, sanitized.get("minecraft:sharpness"));
        assertFalse(sanitized.containsKey("minecraft:vanishing_curse"));

        // Offhand is scanned and clamped through the player inventory path.
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(inventory.getItem(anyInt())).thenReturn(null);
        when(inventory.getArmorContents()).thenReturn(new ItemStack[0]);
        ItemStack offhand = mock(ItemStack.class);
        when(inventory.getItemInOffHand()).thenReturn(offhand);

        java.util.concurrent.atomic.AtomicBoolean offhandSeen = new java.util.concurrent.atomic.AtomicBoolean(false);
        int changed = harness.module.sanitizeInventory(inventory, stack -> {
            if (stack == null || stack != offhand) {
                return false;
            }
            offhandSeen.set(true);
            int clamped = engine.clampEnchantmentKeyLevel("minecraft:sharpness", 10);
            if (clamped < 10) {
                stack.removeEnchantment(null);
                stack.addUnsafeEnchantment(null, clamped);
                return true;
            }
            return false;
        });
        assertEquals(1, changed);
        assertTrue(offhandSeen.get());
        verify(inventory).setItemInOffHand(offhand);
        verify(offhand).removeEnchantment(null);
        verify(offhand).addUnsafeEnchantment(null, 5);
    }

    @Test
    void explicitNonOpBypassOnlyWorksWhenNodeIsAttached(@TempDir Path tempDir) {
        Harness harness = enable(tempDir, """
                enabled: true
                bypass:
                  permission: meloncore.restrictions.bypass
                  allow-op-bypass: false
                """);

        Player opWithoutExplicit = mock(Player.class);
        when(opWithoutExplicit.hasPermission("meloncore.restrictions.bypass")).thenReturn(true);
        when(opWithoutExplicit.isPermissionSet("meloncore.restrictions.bypass")).thenReturn(false);
        assertFalse(harness.module.bypasses(opWithoutExplicit));

        Player explicitNonOp = mock(Player.class);
        when(explicitNonOp.isPermissionSet("meloncore.restrictions.bypass")).thenReturn(true);
        when(explicitNonOp.hasPermission("meloncore.restrictions.bypass")).thenReturn(true);
        when(explicitNonOp.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(false);
        assertTrue(harness.module.bypasses(explicitNonOp));
        assertTrue(harness.module.bypasses(explicitNonOp, Material.BEDROCK));

        Player perItem = mock(Player.class);
        when(perItem.isPermissionSet("meloncore.restrictions.bypass")).thenReturn(false);
        when(perItem.isPermissionSet("meloncore.restrictions.bypass.bedrock")).thenReturn(true);
        when(perItem.hasPermission("meloncore.restrictions.bypass.bedrock")).thenReturn(true);
        when(perItem.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(false);
        assertTrue(harness.module.bypasses(perItem, Material.BEDROCK));
        assertFalse(harness.module.bypasses(perItem, Material.STONE));

        // Wildcard/OP grant must not satisfy an item bypass when allow-op-bypass is false.
        when(perItem.hasPermission("meloncore.__wildcard_probe_never_granted__")).thenReturn(true);
        assertFalse(harness.module.bypasses(perItem, Material.BEDROCK));

        Harness allowOp = enable(tempDir, """
                enabled: true
                bypass:
                  permission: meloncore.restrictions.bypass
                  allow-op-bypass: true
                """);
        Player op = mock(Player.class);
        when(op.hasPermission("meloncore.restrictions.bypass")).thenReturn(true);
        assertTrue(allowOp.module.bypasses(op));
    }

    @Test
    void afkTimeoutTransitionsAndQuitCleanup(@TempDir Path tempDir) {
        AtomicLong clock = new AtomicLong(1_000_000L);
        Harness harness = enable(tempDir, """
                enabled: true
                afk:
                  enabled: true
                  timeout-seconds: 5
                  check-interval-seconds: 1
                  announce: false
                  protection:
                    enabled: true
                    block-player-attacks: true
                    block-mob-attacks: true
                """, clock);

        AfkTracker tracker = harness.module.afkTracker();
        UUID id = UUID.randomUUID();
        tracker.recordActivity(id);
        assertFalse(tracker.isExpired(id, 5000L));
        assertFalse(tracker.isAfk(id));

        clock.addAndGet(4_999L);
        assertFalse(tracker.isExpired(id, 5000L));

        clock.addAndGet(1L);
        assertTrue(tracker.isExpired(id, 5000L));
        assertTrue(tracker.markAfk(id));
        assertFalse(tracker.markAfk(id), "Marking AFK twice must be idempotent");
        assertTrue(harness.module.isAfk(id));

        // Activity clears AFK and resets the timeout window.
        assertTrue(tracker.recordActivityAndClear(id));
        assertFalse(harness.module.isAfk(id));
        assertFalse(tracker.isExpired(id, 5000L));

        clock.addAndGet(5_000L);
        assertTrue(tracker.isExpired(id, 5000L));

        // Module-level toggle and quit cleanup.
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Steve");
        harness.module.toggleAfk(player);
        assertTrue(harness.module.isAfk(id));
        harness.module.toggleAfk(player);
        assertFalse(harness.module.isAfk(id));

        harness.module.setAfk(player, true);
        assertTrue(harness.module.isAfk(id));
        tracker.recordActivity(id);
        harness.module.handlePlayerQuit(player);
        assertFalse(harness.module.isAfk(id));
        assertFalse(tracker.isTracked(id));
        assertEquals(0, tracker.trackedCount());

        harness.module.onDisable();
        assertFalse(harness.module.isActive());
        verify(harness.commands).registerSubCommand(any(RestrictCommand.class));
    }

    @Test
    void validConfigurationPassesValidation() {
        YamlConfiguration valid = yaml("""
                schema-version: 1
                enabled: true
                bypass:
                  permission: meloncore.restrictions.bypass
                  allow-op-bypass: false
                item-policy:
                  enabled: true
                  ban-action: REMOVE
                  banned-items:
                    - bedrock
                  limits:
                    ENDER_PEARL: 16
                  enforce-on-join: true
                  audit-interval-seconds: 60
                enchantments:
                  enabled: true
                  banned:
                    - vanishing_curse
                  max-levels:
                    sharpness: 5
                potions:
                  enabled: true
                  banned-types:
                    - strong_healing
                  banned-effects:
                    - strength
                  ban-tier-two: false
                  apply-to-tipped-arrows: true
                  duration-overrides:
                    speed: 180
                cooldowns:
                  enabled: true
                  items:
                    ENDER_PEARL: 1.0
                    GOLDEN_APPLE: 5
                afk:
                  enabled: true
                  timeout-seconds: 300
                  check-interval-seconds: 10
                  announce: false
                  protection:
                    enabled: true
                    block-player-attacks: true
                    block-mob-attacks: true
                deaths:
                  enabled: true
                  custom-messages: true
                  hide-invisible-names: true
                  hidden-name: Someone
                  messages:
                    by-player: "<victim> was slain by <attacker>"
                  sound:
                    enabled: true
                    name: ENTITY_PLAYER_DEATH
                    volume: 1.0
                    pitch: 1.0
                  particle:
                    enabled: true
                    type: SOUL
                    count: 20
                drops:
                  item-clump:
                    enabled: true
                    radius: 1.5
                    max-stack-size: 0
                  xp-clump:
                    enabled: true
                    radius: 2.0
                  immortal-death-drops:
                    enabled: true
                    tag: meloncore:death_drop
                  glow-custom-drops:
                    enabled: true
                    custom-item-key: meloncore:custom_item
                messages:
                  afk-enabled: "<prefix>AFK"
                  admin:
                    usage: "<prefix>Usage"
                """);
        ValidationResult result = RestrictionsConfig.validate(valid);
        assertTrue(result.isValid(), () -> "Expected valid config, got: " + result.errors());

        RestrictionsConfig parsed = RestrictionsConfig.from(valid);
        assertNotNull(parsed);
        assertTrue(parsed.itemPolicy().bannedItems().contains(Material.BEDROCK));
        assertEquals(16, parsed.itemPolicy().limits().get(Material.ENDER_PEARL));
        assertEquals(20L, parsed.cooldowns().ticks().get(Material.ENDER_PEARL));
        assertEquals(100L, parsed.cooldowns().ticks().get(Material.GOLDEN_APPLE));
        assertEquals(180, parsed.potionPolicy().durationOverridesSeconds().get("minecraft:speed"));
        assertEquals(300, parsed.afk().timeoutSeconds());
    }

    @Test
    void configurationValidationRejectsMalformedValues() {
        YamlConfiguration invalid = yaml("""
                schema-version: 0
                enabled: not-a-boolean
                bypass:
                  allow-op-bypass: nope
                item-policy:
                  enabled: maybe
                  ban-action: EXPLODE
                  banned-items:
                    - not_a_real_material
                  limits:
                    ENDER_PEARL: 0
                    TOTEM_OF_UNDYING: -5
                    STONE: many
                  audit-interval-seconds: -1
                enchantments:
                  banned:
                    - fake_enchantment
                  max-levels:
                    sharpness: 0
                    made_up: 3
                potions:
                  banned-types:
                    - not_a_potion
                  banned-effects:
                    - fake_effect
                  duration-overrides:
                    speed: 0
                    unknown_effect: 10
                cooldowns:
                  items:
                    ENDER_PEARL: 0
                    NOT_A_MATERIAL: 5
                afk:
                  timeout-seconds: 2
                  check-interval-seconds: 0
                deaths:
                  hidden-name: "   "
                  sound:
                    name: NOT_A_SOUND
                    volume: 9.0
                    pitch: 9.0
                  particle:
                    type: NOT_A_PARTICLE
                    count: 0
                drops:
                  item-clump:
                    radius: 50.0
                    max-stack-size: 200
                  xp-clump:
                    radius: 0.01
                  immortal-death-drops:
                    tag: "bad key with spaces"
                messages:
                  afk-enabled: 123
                """);

        ValidationResult result = RestrictionsConfig.validate(invalid);
        assertFalse(result.isValid());
        String joined = String.join("\n", result.errors());
        assertTrue(joined.contains("schema-version"));
        assertTrue(joined.contains("enabled"));
        assertTrue(joined.contains("bypass.allow-op-bypass"));
        assertTrue(joined.contains("item-policy.enabled"));
        assertTrue(joined.contains("item-policy.ban-action"));
        assertTrue(joined.contains("item-policy.banned-items"));
        assertTrue(joined.contains("item-policy.limits.ENDER_PEARL"));
        assertTrue(joined.contains("item-policy.limits.STONE"));
        assertTrue(joined.contains("item-policy.audit-interval-seconds"));
        assertTrue(joined.contains("enchantments.banned"));
        assertTrue(joined.contains("enchantments.max-levels.sharpness"));
        assertTrue(joined.contains("enchantments.max-levels.made_up"));
        assertTrue(joined.contains("potions.banned-types"));
        assertTrue(joined.contains("potions.banned-effects"));
        assertTrue(joined.contains("potions.duration-overrides.speed"));
        assertTrue(joined.contains("cooldowns.items.ENDER_PEARL"));
        assertTrue(joined.contains("cooldowns.items.NOT_A_MATERIAL"));
        assertTrue(joined.contains("afk.timeout-seconds"));
        assertTrue(joined.contains("afk.check-interval-seconds"));
        assertTrue(joined.contains("deaths.hidden-name"));
        assertTrue(joined.contains("deaths.sound.name"));
        assertTrue(joined.contains("deaths.sound.volume"));
        assertTrue(joined.contains("deaths.sound.pitch"));
        assertTrue(joined.contains("deaths.particle.type"));
        assertTrue(joined.contains("deaths.particle.count"));
        assertTrue(joined.contains("drops.item-clump.radius"));
        assertTrue(joined.contains("drops.item-clump.max-stack-size"));
        assertTrue(joined.contains("drops.xp-clump.radius"));
        assertTrue(joined.contains("drops.immortal-death-drops.tag"));
        assertTrue(joined.contains("messages.afk-enabled"));
    }

    @Test
    void configurationValidationRejectsWrongSectionAndListTypes() {
        YamlConfiguration invalid = yaml("""
                item-policy:
                  banned-items: bedrock
                  limits: nope
                enchantments:
                  banned: sharpness
                  max-levels: nope
                potions:
                  banned-effects: speed
                cooldowns:
                  items: nope
                messages:
                  nested:
                    bad: 42
                """);
        ValidationResult result = RestrictionsConfig.validate(invalid);
        assertFalse(result.isValid());
        String joined = String.join("\n", result.errors());
        assertTrue(joined.contains("item-policy.banned-items must be a list"));
        assertTrue(joined.contains("item-policy.limits must be a map"));
        assertTrue(joined.contains("enchantments.banned must be a list"));
        assertTrue(joined.contains("enchantments.max-levels must be a map"));
        assertTrue(joined.contains("potions.banned-effects must be a list"));
        assertTrue(joined.contains("cooldowns.items must be a map"));
        assertTrue(joined.contains("messages.nested.bad must be a string"));
    }

    @Test
    void potionPoliciesDetectBannedTypesEffectsAndTierTwo(@TempDir Path tempDir) {
        String yaml = """
                enabled: true
                potions:
                  enabled: true
                  banned-types:
                    - strong_healing
                  banned-effects:
                    - strength
                  ban-tier-two: true
                  apply-to-tipped-arrows: true
                """;
        Harness harness = enable(tempDir, yaml);
        RestrictionsEngine engine = harness.module.engine();

        assertTrue(engine.isPotionTypeBanned(org.bukkit.potion.PotionType.STRONG_HEALING));
        assertTrue(engine.isTierTwo(org.bukkit.potion.PotionType.STRONG_STRENGTH));
        assertTrue(engine.isPotionTypeBanned(org.bukkit.potion.PotionType.STRONG_STRENGTH));
        assertFalse(engine.isPotionTypeBanned(org.bukkit.potion.PotionType.HEALING));
        assertTrue(engine.isPotionMaterial(Material.SPLASH_POTION));
        assertTrue(engine.isPotionMaterial(Material.TIPPED_ARROW));
        assertTrue(engine.isPotionMaterial(Material.POTION));
        assertFalse(engine.isPotionMaterial(Material.STONE));
        assertTrue(engine.isEffectKeyBanned("minecraft:strength"));
        assertFalse(engine.isEffectKeyBanned("minecraft:speed"));
    }
}
