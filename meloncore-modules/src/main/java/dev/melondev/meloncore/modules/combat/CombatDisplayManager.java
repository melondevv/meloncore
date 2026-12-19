package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Folia-safe per-player combat display. A lightweight entity timer is created ONLY for players
 * with an active tag and is cancelled the moment the tag ends, the player dies/quits, or the
 * module disables. There is no global repeating tick loop.
 */
public final class CombatDisplayManager {

    private static final class PlayerDisplay {
        final BossBar bossBar;
        volatile ScheduledHandle handle;
        volatile boolean bossBarShown;

        PlayerDisplay(BossBar bossBar) {
            this.bossBar = bossBar;
        }
    }

    private final PlatformScheduler scheduler;
    private final CombatTagService tags;
    private final MessageService messages;
    private final Supplier<CombatConfig> configSupplier;
    private final Map<UUID, PlayerDisplay> displays = new ConcurrentHashMap<>();

    public CombatDisplayManager(
            PlatformScheduler scheduler,
            CombatTagService tags,
            MessageService messages,
            Supplier<CombatConfig> configSupplier
    ) {
        this.scheduler = scheduler;
        this.tags = tags;
        this.messages = messages;
        this.configSupplier = configSupplier;
    }

    public void show(Player player) {
        if (player == null) {
            return;
        }
        CombatConfig.DisplayConfig displayConfig = configSupplier.get().tagging().display();
        if (!displayConfig.anyEnabled()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        displays.computeIfAbsent(playerId, id -> {
            BossBar bar = displayConfig.bossBar()
                    ? BossBar.bossBar(Component.empty(), 1.0f, BossBar.Color.RED, BossBar.Overlay.PROGRESS)
                    : null;
            PlayerDisplay display = new PlayerDisplay(bar);
            // BossBar is shown from the entity timer on the player's own region thread.
            ScheduledHandle handle = scheduler.runEntityTimer(
                    player,
                    () -> tick(playerId, player),
                    () -> retire(playerId, player),
                    1L,
                    displayConfig.updateTicks()
            );
            display.handle = handle;
            // If the entity retired synchronously, make sure the map entry is not orphaned.
            if (handle != null && handle.isCancelled()) {
                displays.remove(playerId, display);
            }
            return display;
        });
    }

    private void tick(UUID playerId, Player player) {
        PlayerDisplay display = displays.get(playerId);
        if (display == null) {
            return;
        }
        if (!player.isOnline()) {
            hide(playerId, player);
            return;
        }
        Optional<CombatTagSnapshot> tagOpt = tags.getTag(playerId);
        if (tagOpt.isEmpty()) {
            hide(playerId, player);
            return;
        }
        CombatConfig config = configSupplier.get();
        Instant now = tags.now();
        CombatTagSnapshot snapshot = tagOpt.get();
        long seconds = Math.max(1L, snapshot.remainingSeconds(now));
        String opponent = resolveOpponentName(snapshot.opponentId());
        Map<String, String> placeholders = Map.of(
                "seconds", String.valueOf(seconds),
                "opponent", opponent,
                "reason", snapshot.reason()
        );
        float progress = Math.max(0.01f, Math.min(1.0f, tags.remainingFraction(playerId, now)));

        if (display.bossBar != null && config.tagging().display().bossBar()) {
            if (!display.bossBarShown) {
                try {
                    player.showBossBar(display.bossBar);
                    display.bossBarShown = true;
                } catch (Throwable ignored) {
                    // Player may have disconnected between event and tick
                }
            }
            Component title = messages.parse(config.message("boss-bar-format"), placeholders);
            display.bossBar.name(title);
            display.bossBar.progress(progress);
        } else if (display.bossBar != null) {
            try {
                player.hideBossBar(display.bossBar);
                display.bossBarShown = false;
            } catch (Throwable ignored) {
                // Ignore retired player
            }
        }
        if (config.tagging().display().actionBar()) {
            player.sendActionBar(messages.parse(config.message("action-bar-format"), placeholders));
        }
    }

    private void retire(UUID playerId, Player player) {
        PlayerDisplay display = displays.remove(playerId);
        if (display != null) {
            hideBar(player, display);
        }
    }

    public void hide(UUID playerId, Player player) {
        if (playerId == null) {
            return;
        }
        PlayerDisplay display = displays.remove(playerId);
        if (display != null) {
            if (display.handle != null) {
                try {
                    display.handle.cancel();
                } catch (Throwable ignored) {
                    // Best effort cancellation
                }
            }
            hideBar(player, display);
        }
    }

    public void hideFor(UUID playerId) {
        PlayerDisplay display = displays.remove(playerId);
        if (display == null) {
            return;
        }
        if (display.handle != null) {
            try {
                display.handle.cancel();
            } catch (Throwable ignored) {
                // Best effort cancellation
            }
        }
        Player player = safeOnlinePlayer(playerId);
        if (player == null) {
            return;
        }
        runOnEntity(player, () -> hideBar(player, display));
    }

    public void shutdown() {
        for (UUID playerId : Map.copyOf(displays).keySet()) {
            hideFor(playerId);
        }
        displays.clear();
    }

    public int activeDisplayCount() {
        return displays.size();
    }

    private void hideBar(Player player, PlayerDisplay display) {
        if (display.bossBar == null || player == null || !display.bossBarShown) {
            return;
        }
        try {
            player.hideBossBar(display.bossBar);
        } catch (Throwable ignored) {
            // Player already disconnected
        } finally {
            display.bossBarShown = false;
        }
    }

    private void runOnEntity(Player player, Runnable action) {
        if (player == null || action == null) {
            return;
        }
        try {
            if (Bukkit.getServer() == null || Bukkit.isOwnedByCurrentRegion(player)) {
                action.run();
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to entity scheduler
        }
        try {
            scheduler.runEntity(player, action);
        } catch (Throwable ignored) {
            // Player may be retiring
        }
    }

    private static Player safeOnlinePlayer(UUID playerId) {
        try {
            if (Bukkit.getServer() == null) {
                return null;
            }
            return Bukkit.getPlayer(playerId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String resolveOpponentName(UUID opponentId) {
        if (opponentId == null) {
            return "-";
        }
        try {
            if (Bukkit.getServer() != null) {
                Player opponent = Bukkit.getPlayer(opponentId);
                if (opponent != null) {
                    return opponent.getName();
                }
            }
        } catch (Throwable ignored) {
            // Fall through to compact UUID
        }
        return opponentId.toString().substring(0, 8);
    }
}
