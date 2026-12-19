package dev.melondev.meloncore.modules.smpworld;

import dev.melondev.meloncore.api.service.WorldRuleService;
import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.ConfirmMenu;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.VillagerReplenishTradeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Level;

/**
 * SMP world rules module: SMP start/grace period with persistent state and border
 * expansion, dimension locks, per-world explosion/terrain-grief controls, one-player
 * sleep, villager protection/restock, natural spawn filters, and the admin world GUI.
 * <p>
 * All scheduling uses the Folia-native {@link ModuleContext#scheduler()}; no legacy
 * Bukkit scheduler calls are used anywhere in this module.
 */
public final class SmpWorldModule implements MelonModule, WorldRuleService, Listener {

    public static final String MODULE_ID = SmpWorldConfig.MODULE_ID;
    public static final String PERMISSION_ADMIN = "meloncore.world.admin";
    public static final String PERMISSION_SMP_START = "meloncore.smp.start";
    public static final String PERMISSION_DIMENSION_BYPASS = "meloncore.world.dimension.bypass";

    private static final long GRACE_TIMER_PERIOD_TICKS = 20L;
    private static final long SLEEP_CHECK_DELAY_TICKS = 1L;

    private final LongSupplier clockMillis;
    private final Object stateLock = new Object();
    private final Set<ScheduledHandle> moduleHandles = ConcurrentHashMap.newKeySet();
    private final Set<Long> announcedGraceSeconds = new HashSet<>();

    private volatile ModuleContext ctx;
    private volatile SmpWorldConfig settings = SmpWorldConfig.defaults();

    private boolean graceActive;
    private long graceStartedEpochMs;
    private long graceEndEpochMs;
    private int graceMinutes;
    private BorderState borderState;
    private ScheduledHandle graceTimer;

    private boolean listenerRegistered;
    private boolean commandsRegistered;
    private boolean serviceRegistered;

    public SmpWorldModule() {
        this(System::currentTimeMillis);
    }

    SmpWorldModule(LongSupplier clockMillis) {
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
    }

    @Override
    public String id() {
        return MODULE_ID;
    }

    @Override
    public String displayName() {
        return "SMP World";
    }

    @Override
    public String description() {
        return "SMP grace/border, dimension locks, explosion rules, sleep, and villager controls";
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    @Override
    public void onEnable(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        applyConfig(ctx.config());
        loadState();

        if (!listenerRegistered) {
            ctx.registerListener(this);
            listenerRegistered = true;
        }

        if (ctx.commands() != null) {
            ctx.commands().unregisterSubCommand("smp");
            ctx.commands().unregisterSubCommand("world");
            ctx.commands().registerSubCommand(new SmpSubCommand());
            ctx.commands().registerSubCommand(new WorldSubCommand());
            commandsRegistered = true;
        }

        if (ctx.services() != null) {
            ctx.services().register(WorldRuleService.class, this);
            serviceRegistered = true;
        }

        ensureGraceTimer();
    }

    @Override
    public void onDisable() {
        ModuleContext local = ctx;
        cancelAllModuleHandles();
        if (local != null) {
            saveState(local);
            try {
                local.storage().awaitPath(statePath(local), 3, TimeUnit.SECONDS);
            } catch (Throwable ignored) {
                // Best-effort flush on shutdown
            }
        }

        if (listenerRegistered) {
            HandlerList.unregisterAll(this);
            listenerRegistered = false;
        }

        if (local != null) {
            if (commandsRegistered && local.commands() != null) {
                local.commands().unregisterSubCommand("smp");
                local.commands().unregisterSubCommand("world");
            }
            if (serviceRegistered && local.services() != null) {
                local.services().unregister(WorldRuleService.class);
            }
        }
        commandsRegistered = false;
        serviceRegistered = false;
        ctx = null;
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        if (candidate == null) {
            return ValidationResult.ok().error("Configuration is null.");
        }
        return SmpWorldConfig.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        if (validated == null) {
            return;
        }
        ValidationResult result = SmpWorldConfig.validate(validated);
        if (!result.isValid()) {
            ModuleContext local = ctx;
            if (local != null && local.logger() != null) {
                local.logger().warning("[MelonCore/smp-world] Ignoring invalid reload candidate: "
                        + String.join("; ", result.errors()));
            }
            return;
        }
        applyConfig(validated);
    }

    private void applyConfig(YamlConfiguration yaml) {
        this.settings = SmpWorldConfig.from(yaml == null ? new YamlConfiguration() : yaml);
    }

    SmpWorldConfig settings() {
        return settings;
    }

    // ---------------------------------------------------------------------
    // WorldRuleService
    // ---------------------------------------------------------------------

    @Override
    public boolean isDimensionAllowed(World.Environment environment) {
        if (environment == null) {
            return true;
        }
        SmpWorldConfig.Dimensions dimensions = settings.dimensions();
        return switch (environment) {
            case NETHER -> dimensions.netherEnabled();
            case THE_END -> dimensions.endEnabled();
            default -> true;
        };
    }

    @Override
    public boolean isGracePeriodActive() {
        synchronized (stateLock) {
            return graceActive && clockMillis.getAsLong() < graceEndEpochMs;
        }
    }

    @Override
    public long graceRemainingSeconds() {
        synchronized (stateLock) {
            long now = clockMillis.getAsLong();
            if (!graceActive || now >= graceEndEpochMs) {
                return 0L;
            }
            long remainingMs = graceEndEpochMs - now;
            return (remainingMs + 999L) / 1000L;
        }
    }

    @Override
    public boolean isExplosionAllowed(String worldName, String explosionType) {
        return settings.explosions().isExplosionAllowed(worldName, explosionType);
    }

    public boolean isTerrainGriefAllowed() {
        return settings.explosions().terrainGrief();
    }

    // ---------------------------------------------------------------------
    // SMP start / grace period state
    // ---------------------------------------------------------------------

    private record BorderState(String worldName, double from, double to, int expandSeconds, long startedEpochMs) {}

    boolean startSmp(CommandSender actor, int graceMinutes, double borderFrom, double borderTo, int expandSeconds) {
        ModuleContext local = requireContext();
        SmpWorldConfig current = settings;
        SmpWorldConfig.Grace grace = current.grace();
        SmpWorldConfig.Border border = current.border();

        if (graceMinutes < grace.minMinutes() || graceMinutes > grace.maxMinutes()) {
            throw new IllegalArgumentException("grace-minutes must be between "
                    + grace.minMinutes() + " and " + grace.maxMinutes());
        }
        if (!Double.isFinite(borderFrom) || borderFrom < border.minSize() || borderFrom > border.maxSize()) {
            throw new IllegalArgumentException("border-from must be between "
                    + formatDouble(border.minSize()) + " and " + formatDouble(border.maxSize()));
        }
        if (!Double.isFinite(borderTo) || borderTo < border.minSize() || borderTo > border.maxSize()) {
            throw new IllegalArgumentException("border-to must be between "
                    + formatDouble(border.minSize()) + " and " + formatDouble(border.maxSize()));
        }
        if (expandSeconds < 0 || expandSeconds > SmpWorldConfig.MAX_BORDER_EXPAND_SECONDS) {
            throw new IllegalArgumentException("expand-seconds must be between 0 and "
                    + SmpWorldConfig.MAX_BORDER_EXPAND_SECONDS);
        }

        long now = clockMillis.getAsLong();
        long end = now + (long) graceMinutes * 60_000L;
        synchronized (stateLock) {
            cancelGraceTimerLocked();
            graceActive = true;
            graceStartedEpochMs = now;
            graceEndEpochMs = end;
            graceMinutes = graceMinutes;
            announcedGraceSeconds.clear();
            borderState = new BorderState(border.worldName(), borderFrom, borderTo, expandSeconds, now);
            saveState(local);
        }

        ensureGraceTimer();
        scheduleBorder(local, border.worldName(), borderFrom, borderTo, expandSeconds, now, false);
        broadcast("<prefix><#5CE65C>SMP grace period started for <#E5E7EB>" + graceMinutes
                        + "m<#5CE65C>. Border: <#E5E7EB>" + formatDouble(borderFrom)
                        + " <#9CA3AF>→ <#E5E7EB>" + formatDouble(borderTo)
                        + " <#9CA3AF>over <#E5E7EB>" + expandSeconds + "s<#9CA3AF>.",
                Map.of());
        audit(actor, "smp-start", border.worldName(),
                "minutes=" + graceMinutes + ", border=" + formatDouble(borderFrom)
                        + "->" + formatDouble(borderTo) + ", expand=" + expandSeconds + "s");
        return true;
    }

    boolean stopGrace(CommandSender actor, String source) {
        boolean hadState;
        synchronized (stateLock) {
            hadState = graceActive;
            if (!graceActive) {
                return false;
            }
            cancelGraceTimerLocked();
            graceActive = false;
            graceStartedEpochMs = 0L;
            graceEndEpochMs = 0L;
            graceMinutes = 0;
            borderState = null;
            announcedGraceSeconds.clear();
            ModuleContext local = ctx;
            if (local != null) {
                saveState(local);
            }
        }
        if (!hadState) {
            return false;
        }
        String actorName = actorName(actor);
        broadcast("<prefix><#FBBF24>Grace period stopped by <#E5E7EB>" + actorName + "<#FBBF24>.", Map.of());
        audit(actor, "smp-stopgrace", source == null ? "manual" : source, "stopped");
        return true;
    }

    void startDefaultGrace(Player actor) {
        if (!requireAdmin(actor)) {
            return;
        }
        SmpWorldConfig.Border border = settings.border();
        try {
            startSmp(actor, settings.grace().defaultMinutes(),
                    border.defaultFrom(), border.defaultTo(), border.defaultExpandSeconds());
        } catch (IllegalArgumentException ex) {
            send(actor, "<prefix><#FB7185>Could not start grace period: " + ex.getMessage(), Map.of());
        }
    }

    void stopGraceFromGui(Player actor) {
        if (!requireAdmin(actor)) {
            return;
        }
        boolean stopped = stopGrace(actor, "world-gui");
        if (!stopped) {
            send(actor, "<prefix><#9CA3AF>No grace period is currently active.", Map.of());
        }
    }

    /**
     * Periodic global-region grace tick: expires grace, persists cleared state,
     * and emits configured countdown announcements.
     */
    void tickGrace() {
        long now = clockMillis.getAsLong();
        boolean expired = false;
        boolean announce = false;
        long remainingSeconds = 0L;
        synchronized (stateLock) {
            if (!graceActive) {
                cancelGraceTimerLocked();
                return;
            }
            if (now >= graceEndEpochMs) {
                expired = true;
            } else {
                remainingSeconds = (graceEndEpochMs - now + 999L) / 1000L;
                if (remainingSeconds <= Integer.MAX_VALUE
                        && settings.grace().announceAtSeconds().contains((int) remainingSeconds)
                        && announcedGraceSeconds.add(remainingSeconds)) {
                    announce = true;
                }
            }
        }
        if (expired) {
            expireGrace();
        } else if (announce) {
            broadcast("<prefix><#FBBF24>Grace period ends in <#5CE65C>"
                    + formatDuration(remainingSeconds) + "<#FBBF24>.", Map.of());
        }
    }

    private void expireGrace() {
        synchronized (stateLock) {
            if (!graceActive) {
                return;
            }
            cancelGraceTimerLocked();
            graceActive = false;
            graceStartedEpochMs = 0L;
            graceEndEpochMs = 0L;
            graceMinutes = 0;
            borderState = null;
            announcedGraceSeconds.clear();
            ModuleContext local = ctx;
            if (local != null) {
                saveState(local);
            }
        }
        broadcast("<prefix><#FB7185>Grace period has ended. PvP and damage are now active.", Map.of());
        auditSystem("grace-expired", "grace", "timer expired");
    }

    private void ensureGraceTimer() {
        ModuleContext local = ctx;
        if (local == null) {
            return;
        }
        synchronized (stateLock) {
            if (!graceActive || clockMillis.getAsLong() >= graceEndEpochMs) {
                return;
            }
            if (graceTimer != null && !graceTimer.isCancelled()) {
                return;
            }
            ScheduledHandle handle = local.scheduler().runGlobalTimer(
                    this::tickGrace, GRACE_TIMER_PERIOD_TICKS, GRACE_TIMER_PERIOD_TICKS);
            graceTimer = local.track(handle == null ? ScheduledHandle.NOOP : handle);
        }
    }

    private void cancelGraceTimerLocked() {
        if (graceTimer != null) {
            try {
                graceTimer.cancel();
            } catch (Throwable ignored) {
                // Best effort cancellation
            }
            graceTimer = null;
        }
    }

    private void cancelAllModuleHandles() {
        synchronized (stateLock) {
            cancelGraceTimerLocked();
        }
        for (ScheduledHandle handle : moduleHandles) {
            if (handle != null) {
                try {
                    handle.cancel();
                } catch (Throwable ignored) {
                    // Best effort cancellation
                }
            }
        }
        moduleHandles.clear();
    }

    private void scheduleBorder(
            ModuleContext local,
            String worldName,
            double from,
            double to,
            int expandSeconds,
            long expansionStartedMs,
            boolean resume
    ) {
        if (local == null) {
            return;
        }
        local.scheduler().runGlobal(() -> {
            World world = findWorld(worldName);
            if (world == null) {
                if (Bukkit.getServer() != null) {
                    logWarning(local, "World '" + worldName + "' is not loaded; border update skipped.");
                }
                return;
            }
            WorldBorder border = world.getWorldBorder();
            if (border == null) {
                return;
            }
            if (resume && expandSeconds > 0 && Math.abs(to - from) > 0.001) {
                long elapsedMs = Math.max(0L, clockMillis.getAsLong() - expansionStartedMs);
                long remainingSeconds = expandSeconds - ((elapsedMs + 999L) / 1000L);
                if (remainingSeconds > 0L) {
                    border.setSize(to, remainingSeconds);
                } else {
                    border.setSize(to);
                }
                return;
            }
            border.setSize(from);
            if (expandSeconds > 0 && Math.abs(to - from) > 0.001) {
                border.setSize(to, expandSeconds);
            } else {
                border.setSize(to);
            }
        });
    }

    // ---------------------------------------------------------------------
    // Persistence: data/world-state.yml
    // ---------------------------------------------------------------------

    private Path statePath(ModuleContext local) {
        return local.dataDir().resolve("world-state.yml");
    }

    private void saveState(ModuleContext local) {
        if (local == null || local.storage() == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        synchronized (stateLock) {
            yaml.set("schema-version", 1);
            yaml.set("grace.active", graceActive);
            yaml.set("grace.end-epoch-ms", graceEndEpochMs);
            yaml.set("grace.started-epoch-ms", graceStartedEpochMs);
            yaml.set("grace.minutes", graceMinutes);
            BorderState border = borderState;
            if (border != null) {
                yaml.set("border.world", border.worldName());
                yaml.set("border.from", border.from());
                yaml.set("border.to", border.to());
                yaml.set("border.expand-seconds", border.expandSeconds());
                yaml.set("border.started-epoch-ms", border.startedEpochMs());
            }
        }
        try {
            local.storage().saveAsync(statePath(local), yaml);
        } catch (Throwable ex) {
            logWarning(local, "Failed to persist world-state.yml: " + ex.getMessage());
        }
    }

    private void loadState() {
        ModuleContext local = ctx;
        if (local == null || local.storage() == null) {
            return;
        }
        YamlConfiguration yaml;
        try {
            yaml = local.storage().loadSafe(statePath(local));
        } catch (Throwable ex) {
            logWarning(local, "Failed to load world-state.yml: " + ex.getMessage());
            return;
        }
        if (yaml == null) {
            return;
        }
        long now = clockMillis.getAsLong();
        boolean active = yaml.getBoolean("grace.active", false);
        long end = yaml.getLong("grace.end-epoch-ms", 0L);
        long started = yaml.getLong("grace.started-epoch-ms", 0L);
        int minutes = yaml.getInt("grace.minutes", 0);

        BorderState loadedBorder = null;
        String borderWorld = yaml.getString("border.world", null);
        if (borderWorld != null && !borderWorld.isBlank() && yaml.contains("border.from") && yaml.contains("border.to")) {
            loadedBorder = new BorderState(
                    borderWorld,
                    yaml.getDouble("border.from"),
                    yaml.getDouble("border.to"),
                    Math.max(0, yaml.getInt("border.expand-seconds", 0)),
                    yaml.getLong("border.started-epoch-ms", started)
            );
        }

        boolean restoredActive = active && end > now;
        synchronized (stateLock) {
            if (restoredActive) {
                graceActive = true;
                graceEndEpochMs = end;
                graceStartedEpochMs = started;
                graceMinutes = minutes;
                borderState = loadedBorder;
                announcedGraceSeconds.clear();
            } else {
                graceActive = false;
                graceEndEpochMs = 0L;
                graceStartedEpochMs = 0L;
                graceMinutes = 0;
                borderState = null;
            }
        }

        if (restoredActive) {
            if (loadedBorder != null) {
                scheduleBorder(local, loadedBorder.worldName(), loadedBorder.from(), loadedBorder.to(),
                        loadedBorder.expandSeconds(), loadedBorder.startedEpochMs(), true);
            }
        } else if (active) {
            // Grace expired while the server was offline; clear stale state.
            saveState(local);
        }
    }

    // ---------------------------------------------------------------------
    // Commands
    // ---------------------------------------------------------------------

    private final class SmpSubCommand implements MelonSubCommand {
        @Override
        public String name() {
            return "smp";
        }

        @Override
        public String description() {
            return "Start the SMP grace period or stop it early";
        }

        @Override
        public String usage() {
            return "/melon smp <start|stopgrace> [grace-minutes] [border-from] [border-to] [expand-seconds]";
        }

        @Override
        public String permission() {
            return PERMISSION_SMP_START;
        }

        @Override
        public void execute(CommandSender sender, String label, String[] args) {
            ModuleContext local = ctx;
            if (local == null) {
                return;
            }
            if (!local.permissions().has(sender, PERMISSION_SMP_START)) {
                local.messages().send(sender, "command.no-permission", Map.of("permission", PERMISSION_SMP_START));
                return;
            }
            if (args.length == 0 || "help".equalsIgnoreCase(args[0])) {
                send(sender, "<prefix><#5CE65C>Usage: <#E5E7EB>" + usage(), Map.of());
                return;
            }
            String action = args[0].toLowerCase(Locale.ROOT);
            if ("start".equals(action)) {
                SmpWorldConfig.Border border = settings.border();
                int minutes = args.length >= 2 ? parseInt(args[1], "grace-minutes") : settings.grace().defaultMinutes();
                double from = args.length >= 3 ? parseDouble(args[2], "border-from") : border.defaultFrom();
                double to = args.length >= 4 ? parseDouble(args[3], "border-to") : border.defaultTo();
                int expand = args.length >= 5 ? parseInt(args[4], "expand-seconds") : border.defaultExpandSeconds();
                startSmp(sender, minutes, from, to, expand);
                if (!(sender instanceof Player)) {
                    send(sender, "<prefix><#5CE65C>SMP grace period started for <#E5E7EB>" + minutes
                            + "m<#5CE65C> with border <#E5E7EB>" + formatDouble(from)
                            + " <#9CA3AF>→ <#E5E7EB>" + formatDouble(to)
                            + " <#9CA3AF>over <#E5E7EB>" + expand + "s<#9CA3AF>.", Map.of());
                }
                return;
            }
            if ("stopgrace".equals(action)) {
                boolean stopped = stopGrace(sender, "command");
                if (!stopped) {
                    send(sender, "<prefix><#9CA3AF>No grace period is currently active.", Map.of());
                } else if (!(sender instanceof Player)) {
                    send(sender, "<prefix><#5CE65C>Grace period stopped.", Map.of());
                }
                return;
            }
            throw new IllegalArgumentException("Unknown SMP action '" + args[0] + "'. Use start or stopgrace.");
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return List.of("start", "stopgrace");
            }
            if (args.length >= 2 && "start".equalsIgnoreCase(args[0])) {
                SmpWorldConfig.Border border = settings.border();
                if (args.length == 2) {
                    return List.of(String.valueOf(settings.grace().defaultMinutes()));
                }
                if (args.length == 3) {
                    return List.of(formatDouble(border.defaultFrom()));
                }
                if (args.length == 4) {
                    return List.of(formatDouble(border.defaultTo()));
                }
                if (args.length == 5) {
                    return List.of(String.valueOf(border.defaultExpandSeconds()));
                }
            }
            return List.of();
        }
    }

    private final class WorldSubCommand implements MelonSubCommand {
        @Override
        public String name() {
            return "world";
        }

        @Override
        public String description() {
            return "Open the SMP world management GUI";
        }

        @Override
        public String usage() {
            return "/melon world";
        }

        @Override
        public String permission() {
            return PERMISSION_ADMIN;
        }

        @Override
        public boolean playerOnly() {
            return true;
        }

        @Override
        public void execute(CommandSender sender, String label, String[] args) {
            ModuleContext local = ctx;
            if (local == null) {
                return;
            }
            if (!(sender instanceof Player player)) {
                local.messages().send(sender, "command.player-only");
                return;
            }
            if (!local.permissions().has(player, PERMISSION_ADMIN)) {
                local.messages().send(player, "command.no-permission", Map.of("permission", PERMISSION_ADMIN));
                return;
            }
            openWorldMenu(player);
        }
    }

    // ---------------------------------------------------------------------
    // World management GUI
    // ---------------------------------------------------------------------

    void openWorldMenu(Player player) {
        ModuleContext local = ctx;
        if (local == null || player == null) {
            return;
        }
        if (!requireAdmin(player)) {
            return;
        }
        local.gui().open(player, new WorldManagementMenu());
    }

    private void openWorldSelector(Player player) {
        ModuleContext local = ctx;
        if (local == null || player == null) {
            return;
        }
        if (!requireAdmin(player)) {
            return;
        }
        local.gui().open(player, new WorldSelectorMenu());
    }

    private void openBorderConfirm(Player player, BorderAction action) {
        ModuleContext local = ctx;
        if (local == null || player == null) {
            return;
        }
        if (!requireAdmin(player)) {
            return;
        }
        String label;
        List<String> details;
        switch (action) {
            case SHRINK -> {
                label = "Shrink World Border";
                details = List.of("Reduce border by " + formatDouble(settings.border().step()) + " blocks",
                        "Applies to your current world immediately");
            }
            case EXPAND -> {
                label = "Expand World Border";
                details = List.of("Increase border by " + formatDouble(settings.border().step()) + " blocks",
                        "Applies to your current world immediately");
            }
            case RESET -> {
                label = "Reset World Border";
                details = List.of("Reset border size to " + formatDouble(settings.border().resetSize()),
                        "Recenters on the world spawn");
            }
            default -> {
                label = "Change World Border";
                details = List.of();
            }
        }
        ConfirmMenu confirm = new ConfirmMenu(
                local.messages(),
                PERMISSION_ADMIN,
                label,
                details,
                () -> {
                    if (!requireAdmin(player)) {
                        return;
                    }
                    adjustBorder(player, action);
                    openWorldMenu(player);
                },
                () -> openWorldMenu(player)
        );
        local.gui().open(player, confirm);
    }

    private final class WorldManagementMenu extends MelonMenu {

        WorldManagementMenu() {
            super(6, ctx.messages().parse("<#1B1F24>World Management"), PERMISSION_ADMIN);
        }

        @Override
        protected void populate(Player viewer, Inventory inventory) {
            ModuleContext local = ctx;
            if (local == null) {
                return;
            }
            MessageService messages = local.messages();
            fillFrame(inventory);

            World world = viewer.getWorld();
            String worldName = world != null ? world.getName() : "unknown";
            SmpWorldConfig current = settings;
            SmpWorldConfig.Dimensions dimensions = current.dimensions();

            ItemBuilder info = ItemBuilder.of(Material.PAPER)
                    .name(messages, "<#5CE65C>World: <#E5E7EB>" + worldName)
                    .loreLine(messages, "<#9CA3AF>Nether: <" + (dimensions.netherEnabled() ? "#5CE65C>enabled" : "#FB7185>locked"))
                    .loreLine(messages, "<#9CA3AF>End: <" + (dimensions.endEnabled() ? "#5CE65C>enabled" : "#FB7185>locked"))
                    .loreLine(messages, "<#9CA3AF>Grace: <" + (isGracePeriodActive() ? "#5CE65C>active (" + formatDuration(graceRemainingSeconds()) + ")" : "#FB7185>inactive"))
                    .loreLine(messages, "<#9CA3AF>Terrain grief: <" + (current.explosions().terrainGrief() ? "#5CE65C>allowed" : "#FB7185>blocked"));
            setButton(4, info.build(), PERMISSION_ADMIN, event -> {});

            // Dimension toggles
            setButton(10, toggleIcon(messages, Material.NETHERRACK, "Nether Dimension",
                    dimensions.netherEnabled(), "<#9CA3AF>Click to toggle Nether access"), PERMISSION_ADMIN,
                    event -> {
                        Player player = playerFrom(event);
                        if (player == null) {
                            return;
                        }
                        if (toggleDimension(player, World.Environment.NETHER)) {
                            playClickSound(player);
                            render(player, event.getView().getTopInventory());
                        }
                    });

            setButton(12, toggleIcon(messages, Material.END_STONE, "End Dimension",
                    dimensions.endEnabled(), "<#9CA3AF>Click to toggle End access"), PERMISSION_ADMIN,
                    event -> {
                        Player player = playerFrom(event);
                        if (player == null) {
                            return;
                        }
                        if (toggleDimension(player, World.Environment.THE_END)) {
                            playClickSound(player);
                            render(player, event.getView().getTopInventory());
                        }
                    });

            // Grace period control
            boolean graceActive = isGracePeriodActive();
            ItemBuilder graceIcon = ItemBuilder.of(Material.BEACON)
                    .name(messages, graceActive ? "<#5CE65C>Grace Period: Active" : "<#FB7185>Grace Period: Inactive")
                    .loreLine(messages, graceActive
                            ? "<#E5E7EB>Remaining: <#5CE65C>" + formatDuration(graceRemainingSeconds())
                            : "<#9CA3AF>No active grace protection")
                    .loreLine(messages, graceActive
                            ? "<#9CA3AF>Click to stop grace early (confirmation required)"
                            : "<#9CA3AF>Click to start grace with configured defaults")
                    .glow(graceActive);
            setButton(16, graceIcon.build(), PERMISSION_ADMIN, event -> {
                Player player = playerFrom(event);
                if (player == null || !requireAdmin(player)) {
                    return;
                }
                if (isGracePeriodActive()) {
                    ConfirmMenu confirm = new ConfirmMenu(
                            local.messages(),
                            PERMISSION_ADMIN,
                            "Stop Grace Period",
                            List.of("End grace protection immediately", "Damage rules become active right away"),
                            () -> stopGraceFromGui(player),
                            () -> openWorldMenu(player)
                    );
                    local.gui().open(player, confirm);
                } else {
                    startDefaultGrace(player);
                    playSuccessSound(player);
                    render(player, event.getView().getTopInventory());
                }
            });

            // Gamerule toggles
            addGameRuleButton(viewer, 20, GameRule.KEEP_INVENTORY, Material.CHEST, "Keep Inventory");
            addGameRuleButton(viewer, 21, GameRule.DO_DAYLIGHT_CYCLE, Material.CLOCK, "Daylight Cycle");
            addGameRuleButton(viewer, 22, GameRule.DO_WEATHER_CYCLE, Material.WATER_BUCKET, "Weather Cycle");
            addGameRuleButton(viewer, 23, GameRule.MOB_GRIEFING, Material.IRON_PICKAXE, "Mob Griefing");
            addPvpButton(viewer, 24);

            // Border quick controls
            addBorderButton(30, Material.IRON_TRAPDOOR, "<#FBBF24>Shrink Border",
                    "<#9CA3AF>Shrink by <#E5E7EB>" + formatDouble(current.border().step()) + " blocks",
                    BorderAction.SHRINK);
            addBorderButton(31, Material.PISTON, "<#5CE65C>Expand Border",
                    "<#9CA3AF>Expand by <#E5E7EB>" + formatDouble(current.border().step()) + " blocks",
                    BorderAction.EXPAND);
            addBorderButton(32, Material.COMPASS, "<#9CA3AF>Reset Border",
                    "<#9CA3AF>Reset to <#E5E7EB>" + formatDouble(current.border().resetSize()) + " blocks",
                    BorderAction.RESET);

            // World teleport selector
            ItemBuilder teleport = ItemBuilder.of(Material.ENDER_EYE)
                    .name(messages, "<#5CE65C>World Teleport")
                    .loreLine(messages, "<#9CA3AF>Open the world selector")
                    .loreLine(messages, "<#9CA3AF>Teleports to the selected world spawn")
                    .glow(true);
            setButton(40, teleport.build(), PERMISSION_ADMIN, event -> {
                Player player = playerFrom(event);
                if (player == null) {
                    return;
                }
                playClickSound(player);
                openWorldSelector(player);
            });

            setButton(53, closeButton(messages), PERMISSION_ADMIN, event -> {
                if (event.getWhoClicked() instanceof Player player) {
                    playClickSound(player);
                    player.closeInventory();
                }
            });
        }

        private void addGameRuleButton(
                Player viewer,
                int slot,
                GameRule<Boolean> rule,
                Material material,
                String label
        ) {
            ModuleContext local = ctx;
            if (local == null) {
                return;
            }
            World world = viewer.getWorld();
            boolean enabled = world != null && Boolean.TRUE.equals(world.getGameRuleValue(rule));
            ItemBuilder icon = ItemBuilder.of(material)
                    .name(local.messages(), (enabled ? "<#5CE65C>" : "<#FB7185>") + label)
                    .loreLine(local.messages(), "<#9CA3AF>World: <#E5E7EB>" + (world != null ? world.getName() : "unknown"))
                    .loreLine(local.messages(), "<#9CA3AF>Value: <" + (enabled ? "#5CE65C>true" : "#FB7185>false"))
                    .loreLine(local.messages(), "<#9CA3AF>Click to toggle")
                    .glow(enabled);
            setButton(slot, icon.build(), PERMISSION_ADMIN, event -> {
                Player player = playerFrom(event);
                if (player == null) {
                    return;
                }
                Inventory top = event.getView().getTopInventory();
                playClickSound(player);
                toggleGameRule(player, rule, () -> render(player, top));
            });
        }

        private void addPvpButton(Player viewer, int slot) {
            ModuleContext local = ctx;
            if (local == null) {
                return;
            }
            World world = viewer.getWorld();
            boolean enabled = world != null && world.getPVP();
            org.bukkit.inventory.ItemStack icon = ItemBuilder.of(Material.IRON_SWORD)
                    .name(local.messages(), (enabled ? "<#5CE65C>" : "<#FB7185>") + "PvP")
                    .loreLine(local.messages(), "<#9CA3AF>World: <#E5E7EB>" + (world != null ? world.getName() : "unknown"))
                    .loreLine(local.messages(), "<#9CA3AF>Value: <" + (enabled ? "#5CE65C>true" : "#FB7185>false"))
                    .loreLine(local.messages(), "<#9CA3AF>Click to toggle world PvP")
                    .glow(enabled)
                    .build();
            setButton(slot, icon, PERMISSION_ADMIN, event -> {
                Player player = playerFrom(event);
                if (player == null) {
                    return;
                }
                Inventory top = event.getView().getTopInventory();
                playClickSound(player);
                togglePvp(player, () -> render(player, top));
            });
        }

        private void addBorderButton(int slot, Material material, String name, String lore, BorderAction action) {
            ModuleContext local = ctx;
            if (local == null) {
                return;
            }
            org.bukkit.inventory.ItemStack icon = ItemBuilder.of(material)
                    .name(local.messages(), name)
                    .loreLine(local.messages(), lore)
                    .build();
            setButton(slot, icon, PERMISSION_ADMIN, event -> {
                Player player = playerFrom(event);
                if (player == null) {
                    return;
                }
                playClickSound(player);
                openBorderConfirm(player, action);
            });
        }
    }

    private final class WorldSelectorMenu extends PagedMenu<World> {

        WorldSelectorMenu() {
            super(ctx.messages().parse("<#1B1F24>Select World"), PERMISSION_ADMIN,
                    ctx.messages(), ctx.gui());
        }

        @Override
        protected List<World> loadItems(Player viewer, String filterQuery) {
            if (Bukkit.getServer() == null) {
                return List.of();
            }
            String filter = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
            List<World> worlds = new ArrayList<>(Bukkit.getWorlds());
            worlds.removeIf(world -> world == null
                    || (!filter.isEmpty() && !world.getName().toLowerCase(Locale.ROOT).contains(filter)));
            worlds.sort(Comparator.comparing(World::getName, String.CASE_INSENSITIVE_ORDER));
            return worlds;
        }

        @Override
        protected Button renderEntry(Player viewer, World entry) {
            ModuleContext local = ctx;
            if (local == null || entry == null) {
                return null;
            }
            Material iconMaterial;
            String envName;
            switch (entry.getEnvironment()) {
                case NETHER -> {
                    iconMaterial = Material.NETHERRACK;
                    envName = "Nether";
                }
                case THE_END -> {
                    iconMaterial = Material.END_STONE;
                    envName = "End";
                }
                default -> {
                    iconMaterial = Material.GRASS_BLOCK;
                    envName = "Overworld";
                }
            }
            long players = entry.getPlayers() != null ? entry.getPlayers().size() : 0;
            org.bukkit.inventory.ItemStack icon = ItemBuilder.of(iconMaterial)
                    .name(local.messages(), "<#5CE65C>" + entry.getName())
                    .loreLine(local.messages(), "<#9CA3AF>Environment: <#E5E7EB>" + envName)
                    .loreLine(local.messages(), "<#9CA3AF>Players: <#E5E7EB>" + players)
                    .loreLine(local.messages(), "<#9CA3AF>Click to teleport to spawn")
                    .glow(true)
                    .build();
            return new Button(icon, PERMISSION_ADMIN, event -> {
                Player player = viewer;
                if (event != null && event.getWhoClicked() instanceof Player clicked) {
                    player = clicked;
                }
                if (!requireAdmin(player)) {
                    return;
                }
                playSuccessSound(player);
                player.closeInventory();
                teleportToWorld(player, entry);
            });
        }

        @Override
        protected boolean supportsSearch() {
            return true;
        }

        @Override
        protected Runnable backAction(Player viewer) {
            return () -> openWorldMenu(viewer);
        }
    }

    private enum BorderAction {
        SHRINK,
        EXPAND,
        RESET
    }

    private org.bukkit.inventory.ItemStack toggleIcon(
            MessageService messages,
            Material material,
            String label,
            boolean enabled,
            String lore
    ) {
        return ItemBuilder.of(material)
                .name(messages, (enabled ? "<#5CE65C>" : "<#FB7185>") + label)
                .loreLine(messages, "<#9CA3AF>Status: " + (enabled ? "<#5CE65C>enabled" : "<#FB7185>locked"))
                .loreLine(messages, lore)
                .glow(enabled)
                .build();
    }

    private boolean toggleDimension(Player actor, World.Environment environment) {
        if (!requireAdmin(actor)) {
            return false;
        }
        ModuleContext local = ctx;
        if (local == null) {
            return false;
        }
        String key;
        boolean next;
        String label;
        if (environment == World.Environment.NETHER) {
            key = "dimensions.nether-enabled";
            next = !settings.dimensions().netherEnabled();
            label = "Nether";
        } else if (environment == World.Environment.THE_END) {
            key = "dimensions.end-enabled";
            next = !settings.dimensions().endEnabled();
            label = "End";
        } else {
            return false;
        }
        ValidationResult result = local.configManager() != null
                ? local.configManager().updateModuleSetting(MODULE_ID, key, next)
                : ValidationResult.ok();
        if (result == null) {
            result = ValidationResult.ok();
        }
        if (!result.isValid()) {
            send(actor, "<prefix><#FB7185>Could not update dimension setting: "
                    + (result.errors().isEmpty() ? "validation failed" : result.errors().get(0)), Map.of());
            MelonMenu.playErrorSound(actor);
            return false;
        }
        if (local.configManager() != null) {
            YamlConfiguration updated = local.configManager().moduleConfig(MODULE_ID);
            if (updated != null) {
                applyConfig(updated);
            }
        } else {
            // Defensive fallback when no ConfigManager is present; keeps runtime consistent.
            applyConfig(runtimeOverride(key, next));
        }
        audit(actor, "toggle-dimension", key, next ? "enabled" : "disabled");
        send(actor, "<prefix><#5CE65C>Dimension <#E5E7EB>" + label + "<#5CE65C> is now "
                + (next ? "<#5CE65C>enabled" : "<#FB7185>locked") + "<#5CE65C>.", Map.of());
        return true;
    }

    private YamlConfiguration runtimeOverride(String path, boolean value) {
        ModuleContext local = ctx;
        YamlConfiguration yaml = new YamlConfiguration();
        if (local != null) {
            YamlConfiguration current = local.config();
            if (current != null) {
                try {
                    yaml.loadFromString(current.saveToString());
                } catch (Exception ignored) {
                    // Fall back to defaults below
                }
            }
        }
        yaml.set(path, value);
        return yaml;
    }

    private void toggleGameRule(Player actor, GameRule<Boolean> rule, Runnable afterSuccess) {
        if (!requireAdmin(actor)) {
            return;
        }
        ModuleContext local = ctx;
        if (local == null) {
            return;
        }
        World world = actor.getWorld();
        if (world == null) {
            return;
        }
        boolean next = !Boolean.TRUE.equals(world.getGameRuleValue(rule));
        local.scheduler().runGlobal(() -> {
            world.setGameRule(rule, next);
            audit(actor, "toggle-gamerule", world.getName() + "." + rule.getName(), String.valueOf(next));
            if (afterSuccess != null) {
                local.scheduler().runEntity(actor, afterSuccess);
            }
        });
    }

    private void togglePvp(Player actor, Runnable afterSuccess) {
        if (!requireAdmin(actor)) {
            return;
        }
        ModuleContext local = ctx;
        if (local == null) {
            return;
        }
        World world = actor.getWorld();
        if (world == null) {
            return;
        }
        boolean next = !world.getPVP();
        local.scheduler().runGlobal(() -> {
            world.setPVP(next);
            audit(actor, "toggle-pvp", world.getName(), String.valueOf(next));
            if (afterSuccess != null) {
                local.scheduler().runEntity(actor, afterSuccess);
            }
        });
    }

    private void adjustBorder(Player actor, BorderAction action) {
        if (!requireAdmin(actor)) {
            return;
        }
        ModuleContext local = ctx;
        if (local == null) {
            return;
        }
        World world = actor.getWorld();
        if (world == null) {
            return;
        }
        SmpWorldConfig.Border borderSettings = settings.border();
        local.scheduler().runGlobal(() -> {
            WorldBorder border = world.getWorldBorder();
            if (border == null) {
                return;
            }
            double before = border.getSize();
            double after;
            switch (action) {
                case SHRINK -> after = Math.max(borderSettings.minSize(), before - borderSettings.step());
                case EXPAND -> after = Math.min(borderSettings.maxSize(), before + borderSettings.step());
                default -> {
                    after = clamp(borderSettings.resetSize(), borderSettings.minSize(), borderSettings.maxSize());
                    border.setCenter(world.getSpawnLocation());
                }
            }
            border.setSize(after);
            String actionName = "border-" + action.name().toLowerCase(Locale.ROOT);
            audit(actor, actionName, world.getName(),
                    "from=" + formatDouble(before) + ",to=" + formatDouble(after));
            local.scheduler().runEntity(actor, () -> send(actor,
                    "<prefix><#5CE65C>World border for <#E5E7EB>" + world.getName()
                            + "<#5CE65C>: <#E5E7EB>" + formatDouble(before)
                            + " <#9CA3AF>→ <#E5E7EB>" + formatDouble(after), Map.of()));
        });
    }

    private void teleportToWorld(Player actor, World target) {
        if (!requireAdmin(actor)) {
            return;
        }
        ModuleContext local = ctx;
        if (local == null || target == null) {
            return;
        }
        Location spawn = target.getSpawnLocation();
        Location destination = spawn == null ? new Location(target, 0.5, 64.0, 0.5) : spawn.clone();
        if (spawn != null) {
            destination.add(0.5, 0.0, 0.5);
        }
        local.scheduler().runEntity(actor, () -> {
            audit(actor, "world-teleport", target.getName(),
                    "destination=" + destination.getBlockX() + "," + destination.getBlockY() + "," + destination.getBlockZ());
            try {
                local.scheduler().teleportAsync(actor, destination);
            } catch (Throwable ex) {
                logWarning(local, "Failed to teleport " + actor.getName() + " to " + target.getName()
                        + ": " + ex.getMessage());
            }
        });
    }

    // ---------------------------------------------------------------------
    // Event handling: dimension locks
    // ---------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        World.Environment target = null;
        Location to = event.getTo();
        if (to != null && to.getWorld() != null) {
            target = to.getWorld().getEnvironment();
        }
        if (target == null) {
            PlayerTeleportEvent.TeleportCause cause = event.getCause();
            if (cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
                target = World.Environment.NETHER;
            } else if (cause == PlayerTeleportEvent.TeleportCause.END_PORTAL
                    || cause == PlayerTeleportEvent.TeleportCause.END_GATEWAY) {
                target = World.Environment.THE_END;
            }
        }
        if (target == null || isDimensionAllowed(target)) {
            return;
        }
        if (hasDimensionBypass(player)) {
            return;
        }
        event.setCancelled(true);
        sendDimensionLocked(player, target);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (event instanceof PlayerPortalEvent) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        World.Environment target = to.getWorld().getEnvironment();
        if (isDimensionAllowed(target)) {
            return;
        }
        if (hasDimensionBypass(player)) {
            return;
        }
        event.setCancelled(true);
        sendDimensionLocked(player, target);
    }

    private boolean hasDimensionBypass(Player player) {
        ModuleContext local = ctx;
        if (local == null || local.permissions() == null) {
            return false;
        }
        return local.permissions().hasExplicitBypass(
                player, PERMISSION_DIMENSION_BYPASS, settings.dimensions().allowOpBypass());
    }

    private void sendDimensionLocked(Player player, World.Environment environment) {
        String label = environment == World.Environment.NETHER ? "Nether" : "End";
        send(player, "<prefix><#FB7185>The <#E5E7EB>" + label + "<#FB7185> dimension is locked on this SMP.", Map.of());
    }

    // ---------------------------------------------------------------------
    // Event handling: grace damage protection
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        if (!isGracePeriodActive()) {
            return;
        }
        SmpWorldConfig.GraceProtection mode = settings.grace().protectionMode();
        if (mode == SmpWorldConfig.GraceProtection.ALL) {
            event.setCancelled(true);
            return;
        }
        if (isPlayerCausedDamage(event)) {
            event.setCancelled(true);
        }
    }

    private boolean isPlayerCausedDamage(EntityDamageEvent event) {
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) {
            return false;
        }
        Entity damager = byEntity.getDamager();
        if (damager instanceof Player) {
            return true;
        }
        return damager instanceof Projectile projectile && projectile.getShooter() instanceof Player;
    }

    // ---------------------------------------------------------------------
    // Event handling: explosions and terrain grief
    // ---------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        Entity entity = event.getEntity();
        if (entity == null) {
            return;
        }
        World world = entity.getWorld();
        String worldName = world != null ? world.getName() : null;
        String type = explosionType(entity.getType());
        if (type != null && !isExplosionAllowed(worldName, type)) {
            event.setCancelled(true);
            return;
        }
        if (!settings.explosions().terrainGrief()) {
            List<Block> blocks = event.blockList();
            if (blocks != null) {
                blocks.clear();
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        Block block = event.getBlock();
        World world = block != null ? block.getWorld() : null;
        String worldName = world != null ? world.getName() : null;
        BlockState explodedState = event.getExplodedBlockState();
        Material material = explodedState != null ? explodedState.getType() : (block != null ? block.getType() : null);
        String type = null;
        if (material == Material.RESPAWN_ANCHOR) {
            type = "respawn-anchor";
        } else if (isBedMaterial(material)) {
            type = "bed";
        }
        if (type != null && !isExplosionAllowed(worldName, type)) {
            event.setCancelled(true);
            return;
        }
        if (!settings.explosions().terrainGrief()) {
            List<Block> blocks = event.blockList();
            if (blocks != null) {
                blocks.clear();
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        World world = block.getWorld();
        if (world == null) {
            return;
        }
        String worldName = world.getName();
        Material type = block.getType();
        if (type == Material.RESPAWN_ANCHOR) {
            if (world.getEnvironment() != World.Environment.NETHER
                    && !isExplosionAllowed(worldName, "respawn-anchor")) {
                event.setCancelled(true);
                event.setUseInteractedBlock(Event.Result.DENY);
            }
            return;
        }
        if (isBedMaterial(type)) {
            World.Environment environment = world.getEnvironment();
            boolean explodingDimension = environment == World.Environment.NETHER
                    || environment == World.Environment.THE_END;
            if (explodingDimension && !isExplosionAllowed(worldName, "bed")) {
                event.setCancelled(true);
                event.setUseInteractedBlock(Event.Result.DENY);
            }
        }
    }

    private static String explosionType(EntityType type) {
        if (type == null) {
            return null;
        }
        if (type == EntityType.END_CRYSTAL) {
            return "end-crystal";
        }
        if (type == EntityType.TNT_MINECART) {
            return "tnt-minecart";
        }
        if (type == EntityType.TNT) {
            return "tnt";
        }
        if (type == EntityType.CREEPER) {
            return "creeper";
        }
        return null;
    }

    private static boolean isBedMaterial(Material material) {
        return material != null && material.name().endsWith("_BED") && !"LEGACY_BED".equals(material.name());
    }

    // ---------------------------------------------------------------------
    // Event handling: one-player sleep / percentage night skip
    // ---------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onBedEnter(PlayerBedEnterEvent event) {
        if (!settings.sleep().enabled()) {
            return;
        }
        if (event.useBed() == Event.Result.DENY) {
            return;
        }
        Block bed = event.getBed();
        if (bed == null) {
            return;
        }
        World world = bed.getWorld();
        ModuleContext local = ctx;
        if (world == null || local == null) {
            return;
        }
        ScheduledHandle[] holder = new ScheduledHandle[1];
        Runnable task = () -> {
            try {
                checkAndSkipNight(world);
            } finally {
                ScheduledHandle completed = holder[0];
                if (completed != null) {
                    moduleHandles.remove(completed);
                }
            }
        };
        ScheduledHandle handle = local.scheduler().runGlobalDelayed(task, SLEEP_CHECK_DELAY_TICKS);
        if (handle != null && handle != ScheduledHandle.NOOP) {
            holder[0] = local.track(handle);
            moduleHandles.add(holder[0]);
        }
    }

    void checkAndSkipNight(World world) {
        if (world == null || !settings.sleep().enabled()) {
            return;
        }
        List<Player> players = world.getPlayers();
        if (players == null || players.isEmpty()) {
            return;
        }
        int sleeping = 0;
        for (Player player : players) {
            if (player != null && player.isSleeping()) {
                sleeping++;
            }
        }
        if (sleeping <= 0) {
            return;
        }
        SmpWorldConfig.Sleep sleep = settings.sleep();
        int required = sleep.mode() == SmpWorldConfig.SleepMode.SINGLE
                ? 1
                : (int) Math.ceil(players.size() * (sleep.percentage() / 100.0));
        required = Math.max(1, required);
        if (sleeping < required) {
            return;
        }
        world.setTime(1000L);
        world.setStorm(false);
        world.setThundering(false);
    }

    // ---------------------------------------------------------------------
    // Event handling: villagers, restock, spawn filters
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVillagerDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Villager)) {
            return;
        }
        SmpWorldConfig.VillagerProtection mode = settings.villagers().protectionMode();
        if (mode == SmpWorldConfig.VillagerProtection.OFF) {
            return;
        }
        if (mode == SmpWorldConfig.VillagerProtection.ALL) {
            event.setCancelled(true);
            return;
        }
        if (!isZombieDamage(event)) {
            event.setCancelled(true);
        }
    }

    private boolean isZombieDamage(EntityDamageEvent event) {
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) {
            return false;
        }
        Entity damager = byEntity.getDamager();
        if (damager instanceof Zombie) {
            return true;
        }
        return damager instanceof Projectile projectile && projectile.getShooter() instanceof Zombie;
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!settings.villagers().instantRestock()) {
            return;
        }
        if (!(event.getInventory() instanceof MerchantInventory merchantInventory)) {
            return;
        }
        Merchant merchant = merchantInventory.getMerchant();
        if (!(merchant instanceof Villager villager)) {
            return;
        }
        ModuleContext local = ctx;
        if (local == null) {
            return;
        }
        local.scheduler().runEntity(villager, () -> restockVillager(villager));
    }

    @EventHandler(ignoreCancelled = true)
    public void onVillagerReplenishTrade(VillagerReplenishTradeEvent event) {
        if (!settings.villagers().instantRestock()) {
            return;
        }
        if (!(event.getEntity() instanceof Villager villager)) {
            return;
        }
        ModuleContext local = ctx;
        if (local == null) {
            return;
        }
        local.scheduler().runEntity(villager, () -> restockVillager(villager));
    }

    private void restockVillager(Villager villager) {
        if (villager == null || !villager.isValid()) {
            return;
        }
        List<MerchantRecipe> recipes = villager.getRecipes();
        if (recipes == null || recipes.isEmpty()) {
            villager.setRestocksToday(0);
            return;
        }
        List<MerchantRecipe> refreshed = new ArrayList<>(recipes.size());
        for (MerchantRecipe recipe : recipes) {
            if (recipe == null) {
                continue;
            }
            MerchantRecipe copy = new MerchantRecipe(recipe);
            copy.setUses(0);
            copy.setDemand(0);
            refreshed.add(copy);
        }
        villager.setRecipes(refreshed);
        villager.setRestocksToday(0);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) {
            return;
        }
        SmpWorldConfig.Spawns spawns = settings.spawns();
        Entity entity = event.getEntity();
        if (spawns.blockNaturalHostiles() && entity instanceof Enemy) {
            event.setCancelled(true);
            return;
        }
        if (spawns.blockNaturalAnimals() && entity instanceof Animals) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private ModuleContext requireContext() {
        ModuleContext local = ctx;
        if (local == null) {
            throw new IllegalStateException("smp-world module is not enabled");
        }
        return local;
    }

    private boolean requireAdmin(Player player) {
        ModuleContext local = ctx;
        if (local == null || player == null) {
            return false;
        }
        if (!local.permissions().has(player, PERMISSION_ADMIN)) {
            local.messages().send(player, "command.no-permission", Map.of("permission", PERMISSION_ADMIN));
            MelonMenu.playErrorSound(player);
            return false;
        }
        return true;
    }

    private Player playerFrom(InventoryClickEvent event) {
        return event != null && event.getWhoClicked() instanceof Player player ? player : null;
    }

    private void audit(CommandSender actor, String action, String target, String details) {
        ModuleContext local = ctx;
        if (local == null || local.auditLog() == null) {
            return;
        }
        UUID actorId = actor instanceof Player player ? player.getUniqueId() : null;
        local.auditLog().record(actorId, actorName(actor), MODULE_ID, action, target, details);
    }

    private void auditSystem(String action, String target, String details) {
        ModuleContext local = ctx;
        if (local == null || local.auditLog() == null) {
            return;
        }
        local.auditLog().record(null, "SYSTEM", MODULE_ID, action, target, details);
    }

    private static String actorName(CommandSender actor) {
        if (actor == null) {
            return "SYSTEM";
        }
        String name = actor.getName();
        return name == null || name.isBlank() ? "SYSTEM" : name;
    }

    private void broadcast(String miniMessage, Map<String, String> placeholders) {
        ModuleContext local = ctx;
        if (local == null || local.messages() == null || Bukkit.getServer() == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            local.messages().sendRaw(player, miniMessage, placeholders);
        }
    }

    private void send(CommandSender sender, String miniMessage, Map<String, String> placeholders) {
        ModuleContext local = ctx;
        if (local == null || local.messages() == null || sender == null) {
            return;
        }
        local.messages().sendRaw(sender, miniMessage, placeholders);
    }

    private World findWorld(String configuredName) {
        if (Bukkit.getServer() == null) {
            return null;
        }
        if (configuredName != null && !configuredName.isBlank()) {
            World world = Bukkit.getWorld(configuredName);
            if (world != null) {
                return world;
            }
        }
        List<World> worlds = Bukkit.getWorlds();
        if (worlds == null || worlds.isEmpty()) {
            return null;
        }
        for (World world : worlds) {
            if (world != null && world.getEnvironment() == World.Environment.NORMAL) {
                return world;
            }
        }
        return worlds.get(0);
    }

    private void logWarning(ModuleContext local, String message) {
        if (local != null && local.logger() != null) {
            local.logger().log(Level.WARNING, "[MelonCore/smp-world] " + message);
        }
    }

    private static int parseInt(String raw, String name) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(name + " must be a whole number (got '" + raw + "').");
        }
    }

    private static double parseDouble(String raw, String name) {
        try {
            double value = Double.parseDouble(raw);
            if (!Double.isFinite(value)) {
                throw new NumberFormatException("not finite");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(name + " must be a number (got '" + raw + "').");
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String formatDouble(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.0001) {
            return Long.toString((long) Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String formatDuration(long seconds) {
        long safe = Math.max(0L, seconds);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long secs = safe % 60L;
        if (hours > 0L) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0L) {
            return minutes + "m " + secs + "s";
        }
        return secs + "s";
    }
}
