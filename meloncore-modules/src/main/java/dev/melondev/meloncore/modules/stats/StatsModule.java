package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.event.MelonAchievementUnlockEvent;
import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.service.StatsService;
import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * MelonCore {@code stats} module: UUID-based player statistics, configurable YAML
 * achievements, async-cached leaderboards, commands, and dark charcoal / melon-green GUIs.
 * <p>
 * All hot-path mutations (blocks, kills, deaths) are purely in-memory; disk persistence is
 * batched asynchronously through {@link dev.melondev.meloncore.core.storage.PlayerDataRepository}.
 */
public final class StatsModule implements MelonModule {

    public static final String ID = "stats";
    public static final String PERMISSION_VIEW = "meloncore.stats.view";
    public static final String PERMISSION_OTHERS = "meloncore.stats.others";
    public static final String PERMISSION_LEADERBOARD = "meloncore.leaderboard.view";
    public static final String PERMISSION_ACHIEVEMENTS = "meloncore.achievements.view";

    private ModuleContext ctx;
    private volatile StatsSettings settings = StatsSettings.defaults();
    private volatile StatsManager manager;
    private volatile StatsServiceImpl service;
    private volatile boolean active;
    private boolean commandsRegistered;
    private ScheduledHandle flushHandle;
    private ScheduledHandle leaderboardHandle;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "Player Statistics";
    }

    @Override
    public String description() {
        return "Tracks UUID player stats, achievements, and async-cached leaderboards with GUIs.";
    }

    @Override
    public void onLoad(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        this.settings = StatsSettings.from(ctx.config());
    }

    @Override
    public void onEnable(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        this.settings = StatsSettings.from(ctx.config());

        Logger logger = ctx.logger() == null ? Logger.getLogger("MelonCore-stats") : ctx.logger();
        StatsManager created = new StatsManager(
                ctx.playerData(),
                ctx.storage(),
                ctx.dataDir().resolve("leaderboards.yml"),
                settings,
                System::currentTimeMillis,
                this::handleAchievementUnlock,
                logger
        );
        created.loadPersistedLeaderboards();
        this.manager = created;
        this.service = new StatsServiceImpl(created);

        ctx.services().register(StatsService.class, service);
        ctx.registerListener(new StatsListener(this));

        if (!commandsRegistered) {
            CommandRegistry commands = ctx.commands();
            if (commands != null) {
                StatsCommands.register(this, ctx);
                commandsRegistered = true;
            }
        }

        this.active = true;
        startTimers();
        PlatformScheduler scheduler = ctx.scheduler();
        if (scheduler != null) {
            scheduler.runAsync(created::rebuildLeaderboards);
        }
        // Seed in-memory state for players already online (e.g. module hot-enabled).
        if (Bukkit.getServer() != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (scheduler != null) {
                    scheduler.runEntity(online, () -> handleJoin(online));
                } else {
                    handleJoin(online);
                }
            }
        }
    }

    @Override
    public void onDisable() {
        this.active = false;
        cancelHandle(flushHandle);
        cancelHandle(leaderboardHandle);
        flushHandle = null;
        leaderboardHandle = null;

        StatsManager current = this.manager;
        if (current != null) {
            try {
                current.saveAllOnlineAndClear();
            } catch (Throwable ex) {
                log(Level.WARNING, "[MelonCore/stats] Failed flushing online stats on disable", ex);
            }
        }
        if (ctx != null && ctx.services() != null) {
            ctx.services().unregister(StatsService.class);
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return StatsSettings.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        StatsSettings updated = StatsSettings.from(validated);
        this.settings = updated;
        StatsManager current = this.manager;
        if (current == null) {
            return;
        }
        current.applySettings(updated);
        current.reevaluateAchievements();
        if (active) {
            cancelHandle(flushHandle);
            cancelHandle(leaderboardHandle);
            flushHandle = null;
            leaderboardHandle = null;
            startTimers();
            PlatformScheduler scheduler = ctx == null ? null : ctx.scheduler();
            if (scheduler != null) {
                ctx.track(scheduler.runAsync(current::rebuildLeaderboards));
            }
        }
    }

    private void startTimers() {
        if (ctx == null) {
            return;
        }
        PlatformScheduler scheduler = ctx.scheduler();
        if (scheduler == null) {
            return;
        }
        long flushSeconds = Math.max(5L, settings.flushIntervalSeconds());
        flushHandle = ctx.track(scheduler.runAsyncTimer(this::flushDirtyNow, flushSeconds, flushSeconds, TimeUnit.SECONDS));
        long rebuildSeconds = Math.max(1L, settings.leaderboardIntervalSeconds());
        leaderboardHandle = ctx.track(scheduler.runAsyncTimer(
                this::rebuildLeaderboardsNow, rebuildSeconds, rebuildSeconds, TimeUnit.SECONDS));
    }

    private static void cancelHandle(ScheduledHandle handle) {
        if (handle == null) {
            return;
        }
        try {
            handle.cancel();
        } catch (Throwable ignored) {
            // Best effort cleanup
        }
    }

    private void flushDirtyNow() {
        StatsManager current = this.manager;
        if (current == null || !active) {
            return;
        }
        try {
            current.flushDirty();
        } catch (Throwable ex) {
            log(Level.WARNING, "[MelonCore/stats] Periodic stats flush failed", ex);
        }
    }

    private void rebuildLeaderboardsNow() {
        StatsManager current = this.manager;
        if (current == null || !active) {
            return;
        }
        try {
            current.rebuildLeaderboards();
        } catch (Throwable ex) {
            log(Level.WARNING, "[MelonCore/stats] Leaderboard rebuild failed", ex);
        }
    }

    // ------------------------------------------------------------------
    // Event bridge (called from StatsListener)
    // ------------------------------------------------------------------

    void handleJoin(Player player) {
        if (player == null || !active || manager == null) {
            return;
        }
        try {
            manager.loadForJoin(player.getUniqueId(), player.getName());
        } catch (Throwable ex) {
            log(Level.WARNING, "[MelonCore/stats] Failed loading stats for " + player.getUniqueId(), ex);
        }
    }

    void handleQuit(Player player) {
        if (player == null || manager == null) {
            return;
        }
        try {
            manager.recordQuit(player.getUniqueId());
        } catch (Throwable ex) {
            log(Level.WARNING, "[MelonCore/stats] Failed saving stats for " + player.getUniqueId(), ex);
        }
    }

    void handlePlayerKill(Player killer) {
        if (killer == null || !active || manager == null) {
            return;
        }
        manager.recordPlayerKill(killer.getUniqueId());
    }

    void handlePlayerDeath(Player victim) {
        if (victim == null || !active || manager == null) {
            return;
        }
        manager.recordPlayerDeath(victim.getUniqueId());
    }

    void handleMobKill(Player killer) {
        if (killer == null || !active || manager == null) {
            return;
        }
        manager.recordMobKill(killer.getUniqueId());
    }

    void handleBlockBreak(Player player) {
        if (player == null || !active || manager == null) {
            return;
        }
        manager.recordBlockBreak(player.getUniqueId());
    }

    void handleBlockPlace(Player player) {
        if (player == null || !active || manager == null) {
            return;
        }
        manager.recordBlockPlace(player.getUniqueId());
    }

    private void handleAchievementUnlock(UUID playerId, AchievementRecord achievement) {
        ModuleContext currentCtx = this.ctx;
        if (currentCtx == null) {
            return;
        }
        if (Bukkit.getServer() != null) {
            try {
                Bukkit.getServer().getPluginManager().callEvent(
                        new MelonAchievementUnlockEvent(playerId, achievement));
            } catch (Throwable ex) {
                log(Level.WARNING, "[MelonCore/stats] Failed firing MelonAchievementUnlockEvent for "
                        + achievement.id(), ex);
            }
        }
        MessageService messages = currentCtx.messages();
        if (messages == null) {
            return;
        }
        StatsSettings currentSettings = this.settings;
        Map<String, String> placeholders = Map.of(
                "title", achievement.title(),
                "description", achievement.description(),
                "id", achievement.id()
        );
        Component notice = messages.parse(currentSettings.achievementUnlockedMessage(), placeholders);

        if (Bukkit.getServer() == null) {
            return;
        }
        Player online = Bukkit.getPlayer(playerId);
        if (online != null) {
            PlatformScheduler scheduler = currentCtx.scheduler();
            Runnable notify = () -> {
                online.sendMessage(notice);
                try {
                    online.sendActionBar(notice);
                    online.playSound(online.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.25f);
                } catch (Throwable ignored) {
                    // Sound/actionbar unsupported on some forks; chat notice already delivered
                }
            };
            if (scheduler != null) {
                scheduler.runEntity(online, notify);
            } else {
                notify.run();
            }
        }

        if (currentSettings.broadcastAchievements()) {
            StatsManager currentManager = this.manager;
            String playerName = currentManager == null
                    ? "Unknown"
                    : currentManager.snapshot(playerId).lastKnownName();
            Component broadcast = messages.parse(currentSettings.achievementBroadcastMessage(),
                    Map.of("player", playerName, "title", achievement.title(), "id", achievement.id()));
            PlatformScheduler scheduler = currentCtx.scheduler();
            Runnable announce = () -> {
                if (Bukkit.getServer() != null) {
                    Bukkit.getServer().broadcast(broadcast);
                }
            };
            if (scheduler != null) {
                scheduler.runGlobal(announce);
            } else {
                announce.run();
            }
        }
    }

    // ------------------------------------------------------------------
    // Public GUI entrypoints
    // ------------------------------------------------------------------

    public void openStats(Player viewer, UUID targetId) {
        if (viewer == null || targetId == null || ctx == null || manager == null) {
            return;
        }
        String node = targetId.equals(viewer.getUniqueId()) ? PERMISSION_VIEW : PERMISSION_OTHERS;
        if (!ctx.permissions().has(viewer, node)) {
            sendNoPermission(viewer, node);
            return;
        }
        GuiEngine gui = ctx.gui();
        if (gui != null) {
            gui.open(viewer, new StatsOverviewMenu(this, targetId, node));
        }
    }

    public void openLeaderboard(Player viewer, String metric) {
        if (viewer == null || ctx == null || manager == null) {
            return;
        }
        if (!ctx.permissions().has(viewer, PERMISSION_LEADERBOARD)) {
            sendNoPermission(viewer, PERMISSION_LEADERBOARD);
            return;
        }
        StatsMetric selected = StatsMetric.parse(metric).orElse(StatsMetric.KILLS);
        GuiEngine gui = ctx.gui();
        if (gui != null) {
            gui.open(viewer, new LeaderboardMenu(this, selected));
        }
    }

    public void openAchievements(Player viewer) {
        if (viewer == null || ctx == null || manager == null) {
            return;
        }
        if (!ctx.permissions().has(viewer, PERMISSION_ACHIEVEMENTS)) {
            sendNoPermission(viewer, PERMISSION_ACHIEVEMENTS);
            return;
        }
        GuiEngine gui = ctx.gui();
        if (gui != null) {
            gui.open(viewer, new AchievementsMenu(this));
        }
    }

    void sendNoPermission(Player player, String node) {
        if (ctx != null && ctx.messages() != null) {
            ctx.messages().send(player, "command.no-permission", Map.of("permission", node));
        }
        MelonMenu.playErrorSound(player);
    }

    void sendTemplate(CommandSender sender, String template, Map<String, String> placeholders) {
        if (sender == null || ctx == null || ctx.messages() == null || template == null) {
            return;
        }
        sender.sendMessage(ctx.messages().parse(template, placeholders));
    }

    private void log(Level level, String message, Throwable ex) {
        Logger logger = ctx == null ? null : ctx.logger();
        if (logger != null) {
            logger.log(level, message, ex);
        }
    }

    // ------------------------------------------------------------------
    // Package-private accessors for commands, menus, and tests
    // ------------------------------------------------------------------

    ModuleContext context() {
        return ctx;
    }

    MessageService messages() {
        return ctx == null ? null : ctx.messages();
    }

    StatsManager statsManager() {
        return manager;
    }

    StatsService statsService() {
        return service;
    }

    StatsSettings settings() {
        return settings;
    }

    boolean isActive() {
        return active;
    }
}
