package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Defensive module (MOD-08B):
 * <ul>
 *   <li>Scoped server-side line-of-sight interaction gating (honest Anti-Freecam proxy)</li>
 *   <li>Read-only Paper native Anti-Xray auditor and advisory ore-rate monitor</li>
 *   <li>Native Paper visibility Anti-ESP plus optional ProtocolLib indicator-masking contract</li>
 *   <li>Basic exploit protections: breach/attribute-swap guard, anti-draining, tripwire guard,
 *       salted-hash Anti-Alt, seed command blocker and client-cooperative Xaero advisory</li>
 * </ul>
 * All scheduling uses {@link ModuleContext#scheduler()} exclusively. No raw Netty/NMS
 * access, no server config file edits, and no claim that client-side camera state is observable.
 */
public final class DefensiveModule implements MelonModule {

    public static final String ID = "defensive";

    public static final String PERM_ADMIN = "meloncore.defensive.admin";
    public static final String PERM_ALERTS = "meloncore.defensive.alerts";
    public static final String PERM_FREECAM_BYPASS = "meloncore.defensive.freecam.bypass";
    public static final String PERM_ESP_BYPASS = "meloncore.defensive.esp.bypass";
    public static final String PERM_BREACH_BYPASS = "meloncore.defensive.breach.bypass";
    public static final String PERM_DRAIN_BYPASS = "meloncore.defensive.drain.bypass";
    public static final String PERM_TRIPWIRE_BYPASS = "meloncore.defensive.tripwire.bypass";
    public static final String PERM_SEED_BYPASS = "meloncore.defensive.seed.bypass";
    public static final String PERM_ANTIALT_BYPASS = "meloncore.defensive.antialt.bypass";
    public static final String PERM_XRAY_BYPASS = "meloncore.defensive.xray.bypass";

    private static final String ANTI_ALT_DATA_FILE = "anti-alt.yml";
    private static final long MAINTENANCE_PERIOD_TICKS = 20L;

    private ModuleContext ctx;
    private volatile DefensiveSettings settings = DefensiveSettings.defaults();
    private volatile boolean active;

    private Listener listener;
    private ScheduledHandle maintenanceHandle;

    private final Set<UUID> alertsMuted = ConcurrentHashMap.newKeySet();
    private final BreachSwapGuard breachSwapGuard = new BreachSwapGuard();
    private final OreRateMonitor oreRateMonitor = new OreRateMonitor();
    private final AntiDrainTracker antiDrainTracker = new AntiDrainTracker();
    private final WindowRateLimiter tripwireLimiter = new WindowRateLimiter();

    private AntiAltService antiAltService;
    private AlertDispatcher alertDispatcher;
    private EspController espController;
    private IndicatorMaskingConfig maskingConfig;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "Defensive Protections";
    }

    @Override
    public String description() {
        return "Scoped Anti-Freecam LOS gating, Paper Anti-Xray auditor, native Anti-ESP and basic exploit guards";
    }

    @Override
    public void onLoad(ModuleContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void onEnable(ModuleContext ctx) {
        this.ctx = ctx;
        applySettings(DefensiveSettings.from(ctx.config()));
        this.active = true;

        this.alertDispatcher = new AlertDispatcher(ctx, () -> settings, alertsMuted);

        this.antiAltService = new AntiAltService(ctx.dataDir().resolve(ANTI_ALT_DATA_FILE), ctx.storage());
        this.antiAltService.load();
        applyConfiguredExemptions(settings);

        this.maskingConfig = new IndicatorMaskingConfig() {
            @Override
            public boolean enabled() {
                return settings.antiEsp().enabled();
            }

            @Override
            public boolean maskHealth() {
                DefensiveSettings current = settings;
                return current.antiEsp().enabled() && current.antiEsp().maskHealth();
            }

            @Override
            public boolean maskAbsorption() {
                DefensiveSettings current = settings;
                return current.antiEsp().enabled() && current.antiEsp().maskAbsorption();
            }

            @Override
            public boolean maskEquipment() {
                DefensiveSettings current = settings;
                return current.antiEsp().enabled() && current.antiEsp().maskEquipment();
            }

            @Override
            public boolean isExempt(UUID playerId) {
                if (playerId == null || DefensiveModule.this.ctx == null
                        || DefensiveModule.this.ctx.permissions() == null) {
                    return false;
                }
                try {
                    Player online = Bukkit.getPlayer(playerId);
                    if (online == null) {
                        return false;
                    }
                    return DefensiveModule.this.ctx.permissions().hasExplicitBypass(
                            online, PERM_ESP_BYPASS, settings.allowOpBypass());
                } catch (RuntimeException ex) {
                    return false;
                }
            }
        };
        if (ctx.services() != null) {
            ctx.services().register(IndicatorMaskingConfig.class, maskingConfig);
        }

        this.espController = new EspController(ctx.plugin(), ctx.scheduler(), ctx.permissions(), () -> settings);
        this.listener = new DefensiveListener();
        ctx.registerListener(listener);

        if (ctx.commands() != null) {
            ctx.commands().registerSubCommand(new DefensiveCommand(this));
        }

        if (ctx.scheduler() != null) {
            this.maintenanceHandle = ctx.track(
                    ctx.scheduler().runGlobalTimer(this::runMaintenance, MAINTENANCE_PERIOD_TICKS, MAINTENANCE_PERIOD_TICKS)
            );
        }
    }

    @Override
    public void onDisable() {
        this.active = false;
        if (maintenanceHandle != null) {
            try {
                maintenanceHandle.cancel();
            } catch (Throwable ignored) {
                // Best effort cleanup
            }
            maintenanceHandle = null;
        }
        if (listener != null && ctx != null) {
            try {
                HandlerList.unregisterAll(listener);
            } catch (Throwable ignored) {
                // Best effort cleanup
            }
            listener = null;
        }
        if (ctx != null && ctx.commands() != null) {
            ctx.commands().unregisterSubCommand(ID);
        }
        if (espController != null) {
            try {
                espController.shutdown();
            } catch (Throwable ignored) {
                // Best effort restore
            }
            espController = null;
        }
        if (ctx != null && ctx.services() != null && maskingConfig != null) {
            try {
                IndicatorMaskingConfig current = ctx.services().find(IndicatorMaskingConfig.class).orElse(null);
                if (current == maskingConfig) {
                    ctx.services().unregister(IndicatorMaskingConfig.class);
                }
            } catch (Throwable ignored) {
                // Best effort cleanup
            }
        }
        maskingConfig = null;
        if (antiAltService != null) {
            try {
                antiAltService.saveAsync();
            } catch (Throwable ignored) {
                // Best effort persistence
            }
            antiAltService = null;
        }
        breachSwapGuard.clearAll();
        oreRateMonitor.clearAll();
        antiDrainTracker.clearAll();
        tripwireLimiter.clearAll();
        alertsMuted.clear();
        if (alertDispatcher != null) {
            alertDispatcher.clearAll();
            alertDispatcher = null;
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return DefensiveSettings.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        DefensiveSettings next = DefensiveSettings.from(validated);
        applySettings(next);
        if (antiAltService != null) {
            applyConfiguredExemptions(next);
        }
        if (espController != null) {
            espController.scheduleReconcileAll(1L);
        }
    }

    private void applySettings(DefensiveSettings next) {
        this.settings = next;
        breachSwapGuard.configure(next.breachGuard().swapWindowMs());
        oreRateMonitor.configure(
                next.antiXray().oreWindowMs(),
                next.antiXray().oreAlertThreshold(),
                next.antiXray().oreAlertCooldownMs(),
                next.antiXray().trackedMaterials()
        );
        antiDrainTracker.configure(next.antiDrain().protectWindowMs(), next.antiDrain().maxTrackedBlocks());
        tripwireLimiter.configure(next.tripwireGuard().windowMs(), next.tripwireGuard().maxDisarmsPerWindow());
    }

    private void applyConfiguredExemptions(DefensiveSettings current) {
        if (antiAltService == null || current == null) {
            return;
        }
        for (UUID id : current.antiAlt().exemptUuids()) {
            antiAltService.addExemptUuid(id);
        }
        for (String hash : current.antiAlt().exemptIpHashes()) {
            antiAltService.addExemptHash(hash);
        }
    }

    private void runMaintenance() {
        if (!active) {
            return;
        }
        long now = System.currentTimeMillis();
        breachSwapGuard.prune(now);
        oreRateMonitor.prune(now);
        antiDrainTracker.prune(now);
        tripwireLimiter.prune(now);
        if (alertDispatcher != null) {
            alertDispatcher.prune(now);
        }
        if (espController != null) {
            espController.periodicTick();
        }
    }

    private boolean bypass(Player player, String node) {
        if (player == null || ctx == null || ctx.permissions() == null) {
            return false;
        }
        return ctx.permissions().hasExplicitBypass(player, node, settings.allowOpBypass());
    }

    private void alert(Player subject, String check, String target, String details) {
        if (alertDispatcher != null) {
            alertDispatcher.alert(subject, check, target, details);
        }
    }

    void sendRaw(org.bukkit.command.CommandSender sender, String miniMessage) {
        if (sender == null) {
            return;
        }
        if (ctx != null && ctx.messages() != null) {
            ctx.messages().sendRaw(sender, miniMessage, Map.of());
        }
    }

    void auditAdmin(org.bukkit.command.CommandSender sender, String action, String target, String details) {
        if (ctx == null || ctx.auditLog() == null) {
            return;
        }
        UUID actorId = sender instanceof Player player ? player.getUniqueId() : null;
        String actorName = sender == null ? "console" : sender.getName();
        ctx.auditLog().record(actorId, actorName, ID, action, target, details);
    }

    DefensiveSettings settings() {
        return settings;
    }

    boolean isActive() {
        return active;
    }

    AntiAltService antiAltService() {
        return antiAltService;
    }

    PermissionService permissions() {
        return ctx == null ? null : ctx.permissions();
    }

    boolean setAlerts(Player player, boolean enabled) {
        if (player == null) {
            return false;
        }
        if (enabled) {
            alertsMuted.remove(player.getUniqueId());
        } else {
            alertsMuted.add(player.getUniqueId());
        }
        auditAdmin(player, "alerts-toggle", player.getUniqueId().toString(), enabled ? "enabled" : "disabled");
        return enabled;
    }

    boolean isAlertsEnabled(Player player) {
        return player != null && !alertsMuted.contains(player.getUniqueId());
    }

    List<String> statusLines() {
        DefensiveSettings s = settings;
        List<String> lines = new ArrayList<>();
        lines.add("<#5CE65C><bold>MelonCore Defensive Status</bold>");
        lines.add("<#9CA3AF>Anti-Freecam LOS: " + onOff(s.antiFreecam().enabled())
                + " <#9CA3AF>strictness=<#E5E7EB>" + s.antiFreecam().strictness()
                + " <#9CA3AF>max-distance=<#E5E7EB>" + s.antiFreecam().maxDistance());
        lines.add("<#9CA3AF>Anti-Xray auditor: " + onOff(s.antiXray().auditorEnabled())
                + " <#9CA3AF>ore-rate monitor: " + onOff(s.antiXray().oreRateEnabled())
                + " <#9CA3AF>(" + s.antiXray().oreAlertThreshold() + " ores/"
                + (s.antiXray().oreWindowMs() / 1000L) + "s, advisory only)");
        lines.add("<#9CA3AF>Anti-ESP native: " + onOff(s.antiEsp().enabled())
                + " <#9CA3AF>spectators=" + onOff(s.antiEsp().hideSpectators())
                + " <#9CA3AF>invisible=" + onOff(s.antiEsp().hideInvisibleEntities()));
        lines.add("<#9CA3AF>Breach-swap guard: " + onOff(s.breachGuard().enabled())
                + " <#9CA3AF>window=<#E5E7EB>" + s.breachGuard().swapWindowMs() + "ms"
                + " <#9CA3AF>mode=<#E5E7EB>" + s.breachGuard().mode());
        lines.add("<#9CA3AF>Anti-draining: " + onOff(s.antiDrain().enabled())
                + " <#9CA3AF>window=<#E5E7EB>" + s.antiDrain().protectWindowMs() + "ms");
        lines.add("<#9CA3AF>Tripwire guard: " + onOff(s.tripwireGuard().enabled())
                + " <#9CA3AF>(" + s.tripwireGuard().maxDisarmsPerWindow() + "/"
                + s.tripwireGuard().windowMs() + "ms)");
        lines.add("<#9CA3AF>Anti-alt: " + onOff(s.antiAlt().enabled())
                + " <#9CA3AF>max-accounts=<#E5E7EB>" + s.antiAlt().maxAccountsPerIp()
                + " <#9CA3AF>mode=<#E5E7EB>" + (s.antiAlt().alertOnly() ? "alert-only" : "block"));
        lines.add("<#9CA3AF>Seed guard: " + onOff(s.seedGuard().enabled())
                + " <#9CA3AF>Xaero advisory: " + onOff(s.xaeroAdvisory().enabled())
                + " <#9CA3AF>(client-cooperative)");
        lines.add("<#9CA3AF>OP bypass: <#E5E7EB>" + s.allowOpBypass()
                + " <#9CA3AF>Explicit bypasses remain required by default.");
        return lines;
    }

    private static String onOff(boolean value) {
        return value ? "<#5CE65C>ON" : "<#FB7185>OFF";
    }

    PaperAntiXrayAuditor.Report runXrayAudit() {
        return new PaperAntiXrayAuditor().audit(serverRoot(), settings.antiXray().worldDefaultsPath());
    }

    private Path serverRoot() {
        if (ctx != null && ctx.plugin() != null) {
            try {
                File container = ctx.plugin().getServer().getWorldContainer();
                if (container != null) {
                    return container.toPath().toAbsolutePath().normalize();
                }
            } catch (Throwable ignored) {
                // Fall back to working directory for diagnostics
            }
        }
        return Path.of(".").toAbsolutePath().normalize();
    }

    static String weaponFingerprint(ItemStack item) {
        if (item == null || item.getType() == null || item.getType().isAir()) {
            return "empty";
        }
        StringBuilder sb = new StringBuilder(item.getType().name());
        Map<Enchantment, Integer> enchantments = item.getEnchantments();
        if (enchantments != null && !enchantments.isEmpty()) {
            List<String> parts = new ArrayList<>(enchantments.size());
            for (Map.Entry<Enchantment, Integer> entry : enchantments.entrySet()) {
                Enchantment enchantment = entry.getKey();
                if (enchantment == null || entry.getValue() == null) {
                    continue;
                }
                NamespacedKey key;
                try {
                    key = enchantment.getKey();
                } catch (RuntimeException ex) {
                    continue;
                }
                if (key != null) {
                    parts.add(key + "=" + entry.getValue());
                }
            }
            if (!parts.isEmpty()) {
                Collections.sort(parts);
                sb.append('[').append(String.join(",", parts)).append(']');
            }
        }
        return sb.toString();
    }

    private boolean isContainer(Block block) {
        if (block == null) {
            return false;
        }
        try {
            return block.getState() instanceof InventoryHolder;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static String coords(Block block) {
        if (block == null) {
            return "-";
        }
        String world = block.getWorld() == null ? "?" : block.getWorld().getName();
        return world + " " + block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isEmpty()) {
            return "unknown";
        }
        return hash.length() <= 12 ? hash : hash.substring(0, 12) + "...";
    }

    private final class DefensiveListener implements Listener {

        @EventHandler
        public void onJoin(PlayerJoinEvent event) {
            if (!active) {
                return;
            }
            Player player = event.getPlayer();
            if (settings.antiAlt().enabled() && antiAltService != null) {
                String rawIp = null;
                try {
                    InetSocketAddress socketAddress = player.getAddress();
                    if (socketAddress != null) {
                        InetAddress address = socketAddress.getAddress();
                        rawIp = address != null ? address.getHostAddress() : socketAddress.getHostString();
                    }
                } catch (RuntimeException ignored) {
                    rawIp = null;
                }
                AntiAltService.JoinDecision decision = antiAltService.evaluateJoin(
                        player.getUniqueId(),
                        rawIp,
                        settings.antiAlt().maxAccountsPerIp(),
                        settings.antiAlt().alertOnly()
                );
                if (decision.exceeded() && !bypass(player, PERM_ANTIALT_BYPASS)) {
                    int cap = settings.antiAlt().maxAccountsPerIp();
                    alert(player, "anti-alt", "account cap " + cap,
                            "hashed IP " + shortHash(decision.ipHash()) + " linked=" + decision.linkedCount());
                    if (decision.blocked()) {
                        String kickMini = "<#FB7185>Too many accounts from your connection (limit " + cap
                                + "). Contact staff if this is a mistake.";
                        Runnable kick = () -> {
                            if (!player.isOnline()) {
                                return;
                            }
                            Component kickMessage = ctx != null && ctx.messages() != null
                                    ? ctx.messages().parse(kickMini, Map.of())
                                    : Component.text("Too many accounts from your connection.");
                            player.kick(kickMessage);
                        };
                        if (ctx != null && ctx.scheduler() != null) {
                            ctx.scheduler().runEntityDelayed(player, kick, () -> {}, 1L);
                        } else {
                            kick.run();
                        }
                    }
                }
            }

            if (settings.xaeroAdvisory().enabled()) {
                List<String> markers = new ArrayList<>();
                if (settings.xaeroAdvisory().fairPlay()) {
                    markers.add(XaeroAdvisory.FAIR_PLAY_MARKER);
                }
                if (settings.xaeroAdvisory().disableMinimap()) {
                    markers.add(XaeroAdvisory.DISABLE_MINIMAP_MARKER);
                }
                if (!markers.isEmpty()) {
                    Runnable deliver = () -> {
                        if (!player.isOnline()) {
                            return;
                        }
                        for (String marker : markers) {
                            player.sendMessage(Component.text(marker));
                        }
                    };
                    if (ctx != null && ctx.scheduler() != null) {
                        ctx.scheduler().runEntityDelayed(player, deliver, () -> {}, 5L);
                    } else {
                        deliver.run();
                    }
                }
            }

            if (espController != null) {
                espController.onJoin(player);
            }
        }

        @EventHandler
        public void onQuit(PlayerQuitEvent event) {
            Player player = event.getPlayer();
            UUID id = player.getUniqueId();
            breachSwapGuard.clear(id);
            oreRateMonitor.clear(id);
            antiDrainTracker.removePlacedBy(id);
            tripwireLimiter.clear(id);
            alertsMuted.remove(id);
            if (alertDispatcher != null) {
                alertDispatcher.clearPlayer(id);
            }
            if (espController != null) {
                espController.onQuit(player);
            }
        }

        @EventHandler
        public void onItemHeld(PlayerItemHeldEvent event) {
            if (!active || !settings.breachGuard().enabled()) {
                return;
            }
            Player player = event.getPlayer();
            if (player == null) {
                return;
            }
            PlayerInventory inventory = player.getInventory();
            if (inventory == null) {
                return;
            }
            ItemStack previous = inventory.getItem(event.getPreviousSlot());
            ItemStack next = inventory.getItem(event.getNewSlot());
            breachSwapGuard.recordSlotChange(
                    player.getUniqueId(),
                    weaponFingerprint(previous),
                    weaponFingerprint(next),
                    System.currentTimeMillis()
            );
        }

        @EventHandler
        public void onDamage(EntityDamageByEntityEvent event) {
            if (!active) {
                return;
            }
            Entity damager = event.getDamager();
            if (!(damager instanceof Player attacker)) {
                return;
            }
            Entity victim = event.getEntity();
            if (victim == null || victim.equals(attacker) || !(victim instanceof LivingEntity)) {
                return;
            }
            long now = System.currentTimeMillis();
            if (settings.breachGuard().enabled()) {
                String current = "empty";
                PlayerInventory inventory = attacker.getInventory();
                if (inventory != null) {
                    current = weaponFingerprint(inventory.getItemInMainHand());
                }
                BreachSwapGuard.AttackCheck check = breachSwapGuard.evaluateAttack(attacker.getUniqueId(), current, now);
                if (check.violation() && !bypass(attacker, PERM_BREACH_BYPASS)) {
                    boolean cancel = settings.breachGuard().mode() == DefensiveSettings.BreachMode.CANCEL;
                    if (cancel) {
                        event.setCancelled(true);
                    }
                    alert(attacker, "breach-swap", victimName(victim),
                            "weapon attributes changed " + check.elapsedMs() + "ms before attack"
                                    + (cancel ? " (cancelled)" : " (alert only)"));
                    if (cancel) {
                        return;
                    }
                }
            }
            if (settings.antiFreecam().enabled() && settings.antiFreecam().checkMeleeAttack()
                    && !bypass(attacker, PERM_FREECAM_BYPASS)) {
                if (!LineOfSightGate.hasSightToEntity(
                        attacker, victim, settings.antiFreecam().strictness(), settings.antiFreecam().maxDistance())) {
                    event.setCancelled(true);
                    alert(attacker, "freecam", victimName(victim), "melee attack without line of sight");
                }
            }
        }

        @EventHandler
        public void onBlockBreak(BlockBreakEvent event) {
            if (!active) {
                return;
            }
            Player player = event.getPlayer();
            Block block = event.getBlock();
            if (player == null || block == null) {
                return;
            }
            Material type = block.getType();
            long now = System.currentTimeMillis();
            if (type != null) {
                String materialName = type.name().toLowerCase(Locale.ROOT);
                if (settings.antiXray().oreRateEnabled() && settings.antiXray().trackedMaterials().contains(materialName)) {
                    Optional<OreRateMonitor.OreRateAlert> oreAlertOpt = oreRateMonitor.recordMined(player.getUniqueId(), materialName, now);
                    if (oreAlertOpt.isPresent() && !bypass(player, PERM_XRAY_BYPASS)) {
                        OreRateMonitor.OreRateAlert oreAlert = oreAlertOpt.get();
                        alert(player, "xray-ore-rate", materialName,
                                "mined " + oreAlert.countInWindow() + " tracked ores within "
                                        + (settings.antiXray().oreWindowMs() / 1000L) + "s (advisory only)");
                    }
                }
            }
            if (type != null && settings.tripwireGuard().enabled()
                    && (type == Material.TRIPWIRE || type == Material.TRIPWIRE_HOOK)
                    && !bypass(player, PERM_TRIPWIRE_BYPASS)) {
                boolean allowed = tripwireLimiter.tryAcquire(
                        player.getUniqueId(),
                        now,
                        settings.tripwireGuard().maxDisarmsPerWindow(),
                        settings.tripwireGuard().windowMs()
                );
                if (!allowed) {
                    event.setCancelled(true);
                    alert(player, "tripwire", coords(block), "rapid tripwire disarm/break loop");
                    return;
                }
            }
            if (settings.antiFreecam().enabled() && settings.antiFreecam().checkBlockBreak()
                    && !bypass(player, PERM_FREECAM_BYPASS)) {
                if (!LineOfSightGate.hasSightToBlock(
                        player, block, settings.antiFreecam().strictness(), settings.antiFreecam().maxDistance())) {
                    event.setCancelled(true);
                    alert(player, "freecam", coords(block), "block break without line of sight");
                }
            }
        }

        @EventHandler
        public void onBlockPlace(BlockPlaceEvent event) {
            if (!active) {
                return;
            }
            Player player = event.getPlayer();
            if (player == null) {
                return;
            }
            Block placed = event.getBlockPlaced();
            if (settings.antiDrain().enabled() && placed != null && placed.isLiquid()) {
                antiDrainTracker.recordPlacement(
                        player.getUniqueId(),
                        placed.getWorld() == null ? "" : placed.getWorld().getName(),
                        placed.getX(),
                        placed.getY(),
                        placed.getZ(),
                        System.currentTimeMillis()
                );
            }
            Block against = event.getBlockAgainst();
            if (settings.antiFreecam().enabled() && settings.antiFreecam().checkBlockPlace()
                    && against != null && !bypass(player, PERM_FREECAM_BYPASS)) {
                if (!LineOfSightGate.hasSightToBlock(
                        player, against, settings.antiFreecam().strictness(), settings.antiFreecam().maxDistance())) {
                    event.setCancelled(true);
                    alert(player, "freecam", coords(against), "block place without line of sight");
                }
            }
        }

        @EventHandler
        public void onInteract(PlayerInteractEvent event) {
            if (!active) {
                return;
            }
            Block clicked = event.getClickedBlock();
            Player player = event.getPlayer();
            if (clicked == null || player == null) {
                return;
            }
            Action action = event.getAction();
            if (action == Action.RIGHT_CLICK_BLOCK && clicked.getType() == Material.TRIPWIRE_HOOK
                    && settings.tripwireGuard().enabled() && !bypass(player, PERM_TRIPWIRE_BYPASS)) {
                boolean allowed = tripwireLimiter.tryAcquire(
                        player.getUniqueId(),
                        System.currentTimeMillis(),
                        settings.tripwireGuard().maxDisarmsPerWindow(),
                        settings.tripwireGuard().windowMs()
                );
                if (!allowed) {
                    event.setCancelled(true);
                    alert(player, "tripwire", coords(clicked), "rapid tripwire hook interaction");
                    return;
                }
            }
            if (action == Action.RIGHT_CLICK_BLOCK
                    && settings.antiFreecam().enabled()
                    && settings.antiFreecam().checkContainerInteract()
                    && isContainer(clicked)
                    && !bypass(player, PERM_FREECAM_BYPASS)) {
                if (!LineOfSightGate.hasSightToBlock(
                        player, clicked, settings.antiFreecam().strictness(), settings.antiFreecam().maxDistance())) {
                    event.setCancelled(true);
                    alert(player, "freecam", coords(clicked), "container interact without line of sight");
                }
            }
        }

        @EventHandler
        public void onBucketEmpty(PlayerBucketEmptyEvent event) {
            if (!active || !settings.antiDrain().enabled()) {
                return;
            }
            Player player = event.getPlayer();
            Block clicked = event.getBlockClicked();
            if (player == null || clicked == null || event.getBlockFace() == null) {
                return;
            }
            Material bucket = event.getBucket();
            if (bucket == null) {
                return;
            }
            String bucketName = bucket.name();
            if (!bucketName.contains("WATER") && !bucketName.contains("LAVA")) {
                return;
            }
            Block placed = clicked.getRelative(event.getBlockFace());
            antiDrainTracker.recordPlacement(
                    player.getUniqueId(),
                    placed.getWorld() == null ? "" : placed.getWorld().getName(),
                    placed.getX(),
                    placed.getY(),
                    placed.getZ(),
                    System.currentTimeMillis()
            );
        }

        @EventHandler
        public void onBucketFill(PlayerBucketFillEvent event) {
            if (!active || !settings.antiDrain().enabled()) {
                return;
            }
            Player player = event.getPlayer();
            if (player == null || bypass(player, PERM_DRAIN_BYPASS)) {
                return;
            }
            Block clicked = event.getBlockClicked();
            if (clicked == null) {
                return;
            }
            Material type = clicked.getType();
            if (type != Material.WATER && type != Material.LAVA && !clicked.isLiquid()) {
                return;
            }
            String worldName = clicked.getWorld() == null ? "" : clicked.getWorld().getName();
            if (antiDrainTracker.isProtectedFrom(
                    player.getUniqueId(), worldName, clicked.getX(), clicked.getY(), clicked.getZ(),
                    System.currentTimeMillis())) {
                event.setCancelled(true);
                alert(player, "anti-drain", coords(clicked), "attempted to scoop a recently placed fluid");
            }
        }

        @EventHandler
        public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
            if (!active || !settings.seedGuard().enabled()) {
                return;
            }
            Player player = event.getPlayer();
            if (player == null || bypass(player, PERM_SEED_BYPASS)) {
                return;
            }
            String message = event.getMessage();
            if (SeedCommandFilter.isBlocked(message, settings.seedGuard().blockedCommands())) {
                event.setCancelled(true);
                sendRaw(player, "<#FB7185>World seed and locate commands are blocked by MelonCore fair-play protections.");
                String root = SeedCommandFilter.rootCommand(message);
                alert(player, "seed-command", root.isEmpty() ? "command" : root, "blocked command use");
            }
        }

        @EventHandler
        public void onCommandSend(PlayerCommandSendEvent event) {
            if (!active || !settings.seedGuard().enabled()) {
                return;
            }
            Player player = event.getPlayer();
            if (player == null || bypass(player, PERM_SEED_BYPASS)) {
                return;
            }
            Set<String> blocked = settings.seedGuard().blockedCommands();
            event.getCommands().removeIf(command -> {
                if (command == null) {
                    return false;
                }
                return blocked.contains(SeedCommandFilter.stripNamespace(command.toLowerCase(Locale.ROOT)));
            });
        }

        @EventHandler
        public void onGameModeChange(PlayerGameModeChangeEvent event) {
            if (active && espController != null) {
                espController.onGameModeChange(event.getPlayer(), event.getNewGameMode());
            }
        }

        @EventHandler
        public void onRespawn(PlayerRespawnEvent event) {
            if (active && espController != null) {
                espController.onRespawn(event.getPlayer());
            }
        }

        @EventHandler
        public void onPotionEffect(EntityPotionEffectEvent event) {
            if (active && espController != null) {
                espController.onPotionEffect(event.getEntity(), event);
            }
        }

        @EventHandler
        public void onEntityDeath(EntityDeathEvent event) {
            if (active && espController != null) {
                espController.onEntityDeath(event.getEntity());
            }
        }

        @EventHandler
        public void onChangedWorld(PlayerChangedWorldEvent event) {
            if (active && espController != null) {
                espController.scheduleReconcileAll(1L);
            }
        }
    }

    private static String victimName(Entity victim) {
        if (victim == null) {
            return "-";
        }
        if (victim instanceof Player player && player.getName() != null && !player.getName().isBlank()) {
            return player.getName();
        }
        return victim.getType() == null ? "entity" : victim.getType().name().toLowerCase(Locale.ROOT);
    }
}
