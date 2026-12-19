package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Native Paper visibility controller for scoped Anti-ESP: hides spectator players and
 * invisible living entities from non-bypass viewers using {@code Player#hidePlayer}
 * and {@code Player#hideEntity}. Every viewer refresh runs on that viewer's entity
 * scheduler thread for Folia safety.
 */
final class EspController {

    private final JavaPlugin plugin;
    private final PlatformScheduler scheduler;
    private final PermissionService permissions;
    private final Supplier<DefensiveSettings> settings;

    private final Map<UUID, Set<UUID>> hiddenByViewer = new ConcurrentHashMap<>();
    private final Set<UUID> spectators = ConcurrentHashMap.newKeySet();
    private final Set<UUID> invisiblePlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Entity> invisibleEntities = new ConcurrentHashMap<>();
    private final AtomicBoolean reconcileScheduled = new AtomicBoolean(false);

    EspController(
            JavaPlugin plugin,
            PlatformScheduler scheduler,
            PermissionService permissions,
            Supplier<DefensiveSettings> settings
    ) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.permissions = permissions;
        this.settings = settings;
    }

    void onJoin(Player player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUniqueId();
        hiddenByViewer.remove(id);
        invisiblePlayers.remove(id);
        if (player.getGameMode() == GameMode.SPECTATOR) {
            spectators.add(id);
        } else {
            spectators.remove(id);
        }
        scheduleReconcileAll(1L);
    }

    void onQuit(Player player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUniqueId();
        spectators.remove(id);
        invisiblePlayers.remove(id);
        invisibleEntities.remove(id);
        hiddenByViewer.remove(id);
        scheduleReconcileAll(1L);
    }

    void onGameModeChange(Player player, GameMode newGameMode) {
        if (player == null || newGameMode == null) {
            return;
        }
        if (newGameMode == GameMode.SPECTATOR) {
            spectators.add(player.getUniqueId());
        } else {
            spectators.remove(player.getUniqueId());
        }
        scheduleReconcileAll(1L);
    }

    void onRespawn(Player player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUniqueId();
        invisiblePlayers.remove(id);
        if (player.getGameMode() == GameMode.SPECTATOR) {
            spectators.add(id);
        } else {
            spectators.remove(id);
        }
        scheduleReconcileAll(1L);
    }

    void onPotionEffect(Entity entity, EntityPotionEffectEvent event) {
        if (entity == null || event == null) {
            return;
        }
        PotionEffect newEffect = event.getNewEffect();
        PotionEffect oldEffect = event.getOldEffect();
        boolean newIsInvisibility = newEffect != null && PotionEffectType.INVISIBILITY.equals(newEffect.getType());
        boolean oldIsInvisibility = oldEffect != null && PotionEffectType.INVISIBILITY.equals(oldEffect.getType());
        if (!newIsInvisibility && !oldIsInvisibility) {
            return;
        }
        EntityPotionEffectEvent.Action action = event.getAction();
        boolean nowInvisible;
        if (action == EntityPotionEffectEvent.Action.REMOVED || action == EntityPotionEffectEvent.Action.CLEARED) {
            nowInvisible = false;
        } else {
            nowInvisible = newIsInvisibility;
        }

        UUID id = entity.getUniqueId();
        if (entity instanceof Player) {
            if (nowInvisible) {
                invisiblePlayers.add(id);
            } else {
                invisiblePlayers.remove(id);
            }
        } else if (entity instanceof LivingEntity) {
            if (nowInvisible) {
                invisibleEntities.put(id, entity);
            } else {
                invisibleEntities.remove(id);
            }
        }
        scheduleReconcileAll(1L);
    }

    void onEntityDeath(Entity entity) {
        if (entity == null) {
            return;
        }
        UUID id = entity.getUniqueId();
        if (entity instanceof Player) {
            invisiblePlayers.remove(id);
        } else {
            invisibleEntities.remove(id);
        }
        scheduleReconcileAll(1L);
    }

    private volatile boolean shutdownRequested = false;
    private volatile ScheduledHandle pendingReconcile;

    void periodicTick() {
        if (shutdownRequested) {
            return;
        }
        invisibleEntities.entrySet().removeIf(entry -> {
            Entity entity = entry.getValue();
            if (entity == null) {
                return true;
            }
            return org.bukkit.Bukkit.isOwnedByCurrentRegion(entity) && !entity.isValid();
        });
        scheduleReconcileAll(0L);
    }

    void scheduleReconcileAll(long delayTicks) {
        if (shutdownRequested || plugin == null || scheduler == null || !plugin.isEnabled()) {
            return;
        }
        if (!reconcileScheduled.compareAndSet(false, true)) {
            return;
        }
        Runnable task = () -> {
            reconcileScheduled.set(false);
            if (!shutdownRequested) {
                reconcileAllNow();
            }
        };
        ScheduledHandle handle;
        try {
            handle = delayTicks <= 0L
                    ? scheduler.runGlobal(task)
                    : scheduler.runGlobalDelayed(task, delayTicks);
            pendingReconcile = handle;
        } catch (Throwable ex) {
            reconcileScheduled.set(false);
            return;
        }
        if (handle == null) {
            reconcileScheduled.set(false);
        }
    }

    private void reconcileAllNow() {
        if (plugin == null || !plugin.isEnabled()) {
            return;
        }
        List<Player> online;
        try {
            online = List.copyOf(Bukkit.getOnlinePlayers());
        } catch (RuntimeException ex) {
            return;
        }
        for (Player viewer : online) {
            if (viewer == null || !viewer.isOnline()) {
                continue;
            }
            Runnable sync = () -> reconcileViewer(viewer);
            try {
                scheduler.runEntity(viewer, sync);
            } catch (Throwable ignored) {
                // Best effort; periodic tick retries
            }
        }
    }

    private void reconcileViewer(Player viewer) {
        if (plugin == null || viewer == null || !viewer.isOnline()) {
            return;
        }
        UUID viewerId = viewer.getUniqueId();
        if (viewer.getGameMode() == GameMode.SPECTATOR) {
            spectators.add(viewerId);
        } else {
            spectators.remove(viewerId);
        }
        if (viewer.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            invisiblePlayers.add(viewerId);
        } else {
            invisiblePlayers.remove(viewerId);
        }
        Set<UUID> hidden = hiddenByViewer.computeIfAbsent(viewerId, key -> ConcurrentHashMap.newKeySet());
        DefensiveSettings current = settings.get();
        boolean active = current.antiEsp().enabled();
        boolean bypass = permissions != null
                && permissions.hasExplicitBypass(viewer, DefensiveModule.PERM_ESP_BYPASS, current.allowOpBypass());

        Set<UUID> desired = new HashSet<>();
        if (active && !bypass) {
            if (current.antiEsp().hideSpectators() && viewer.getGameMode() != GameMode.SPECTATOR) {
                for (UUID spectatorId : spectators) {
                    if (!viewerId.equals(spectatorId)) {
                        desired.add(spectatorId);
                    }
                }
            }
            if (current.antiEsp().hideInvisibleEntities()) {
                for (UUID invisibleId : invisiblePlayers) {
                    if (!viewerId.equals(invisibleId)) {
                        desired.add(invisibleId);
                    }
                }
                for (Map.Entry<UUID, Entity> entry : invisibleEntities.entrySet()) {
                    Entity entity = entry.getValue();
                    if (entity != null && entity.isValid() && !viewerId.equals(entry.getKey())) {
                        desired.add(entry.getKey());
                    }
                }
            }
        }

        for (UUID targetId : desired) {
            if (hidden.contains(targetId)) {
                continue;
            }
            Player targetPlayer = findPlayer(targetId);
            if (targetPlayer != null) {
                try {
                    viewer.hidePlayer(plugin, targetPlayer);
                    hidden.add(targetId);
                } catch (Throwable ignored) {
                    // Target may have disconnected during iteration
                }
                continue;
            }
            Entity targetEntity = invisibleEntities.get(targetId);
            if (targetEntity == null) {
                targetEntity = findEntity(targetId);
            }
            if (targetEntity != null && targetEntity.isValid() && !(targetEntity instanceof Player)) {
                try {
                    viewer.hideEntity(plugin, targetEntity);
                    hidden.add(targetId);
                } catch (Throwable ignored) {
                    // Entity may have been removed during iteration
                }
            }
        }

        for (UUID hiddenId : new ArrayList<>(hidden)) {
            if (desired.contains(hiddenId)) {
                continue;
            }
            Player targetPlayer = findPlayer(hiddenId);
            if (targetPlayer != null) {
                try {
                    viewer.showPlayer(plugin, targetPlayer);
                } catch (Throwable ignored) {
                    // Best effort unhide
                }
            }
            Entity targetEntity = invisibleEntities.get(hiddenId);
            if (targetEntity != null) {
                try {
                    viewer.showEntity(plugin, targetEntity);
                } catch (Throwable ignored) {
                    // Best effort unhide
                }
            }
            hidden.remove(hiddenId);
        }
    }

    private static Player findPlayer(UUID id) {
        if (id == null) {
            return null;
        }
        try {
            return Bukkit.getPlayer(id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static Entity findEntity(UUID id) {
        if (id == null) {
            return null;
        }
        try {
            return Bukkit.getEntity(id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    void shutdown() {
        shutdownRequested = true;
        ScheduledHandle h = pendingReconcile;
        pendingReconcile = null;
        if (h != null) {
            h.cancel();
        }
        if (plugin != null) {
            for (Map.Entry<UUID, Set<UUID>> entry : hiddenByViewer.entrySet()) {
                Player viewer = findPlayer(entry.getKey());
                if (viewer == null) {
                    continue;
                }
                for (UUID hiddenId : entry.getValue()) {
                    Player targetPlayer = findPlayer(hiddenId);
                    if (targetPlayer != null) {
                        try {
                            viewer.showPlayer(plugin, targetPlayer);
                        } catch (Throwable ignored) {
                            // Best effort restore on shutdown
                        }
                    }
                    Entity targetEntity = invisibleEntities.get(hiddenId);
                    if (targetEntity != null) {
                        try {
                            viewer.showEntity(plugin, targetEntity);
                        } catch (Throwable ignored) {
                            // Best effort restore on shutdown
                        }
                    }
                }
            }
        }
        hiddenByViewer.clear();
        spectators.clear();
        invisiblePlayers.clear();
        invisibleEntities.clear();
        reconcileScheduled.set(false);
    }
}
