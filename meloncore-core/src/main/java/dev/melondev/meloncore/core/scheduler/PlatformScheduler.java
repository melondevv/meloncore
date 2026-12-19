package dev.melondev.meloncore.core.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Folia-native scheduler abstraction using Paper's GlobalRegionScheduler, RegionScheduler,
 * EntityScheduler, and AsyncScheduler. Prohibits legacy BukkitScheduler usage across all modules.
 */
public class PlatformScheduler {

    private final Plugin plugin;
    private final boolean folia;
    private final Set<ScheduledHandle> tracked = ConcurrentHashMap.newKeySet();

    public PlatformScheduler(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.folia = detectFolia();
    }

    public static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public boolean isFolia() {
        return folia;
    }

    public ScheduledHandle runGlobal(Runnable task) {
        Objects.requireNonNull(task, "task");
        return track(Bukkit.getGlobalRegionScheduler().run(plugin, ignored -> task.run()));
    }

    public ScheduledHandle runGlobalDelayed(Runnable task, long delayTicks) {
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, delayTicks);
        return track(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, ignored -> task.run(), safeDelay));
    }

    public ScheduledHandle runGlobalTimer(Runnable task, long initialDelayTicks, long periodTicks) {
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, initialDelayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        return track(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, ignored -> task.run(), safeDelay, safePeriod));
    }

    public ScheduledHandle runRegion(Location location, Runnable task) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(task, "task");
        return track(Bukkit.getRegionScheduler().run(plugin, location, ignored -> task.run()));
    }

    public ScheduledHandle runRegion(World world, int chunkX, int chunkZ, Runnable task) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(task, "task");
        return track(Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ, ignored -> task.run()));
    }

    public ScheduledHandle runRegionDelayed(Location location, Runnable task, long delayTicks) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, delayTicks);
        return track(Bukkit.getRegionScheduler().runDelayed(plugin, location, ignored -> task.run(), safeDelay));
    }

    public ScheduledHandle runEntity(Entity entity, Runnable task, Runnable retired) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        ScheduledTask scheduled = entity.getScheduler().run(plugin, ignored -> task.run(), retired);
        return scheduled == null ? ScheduledHandle.NOOP : track(scheduled);
    }

    public ScheduledHandle runEntity(Entity entity, Runnable task) {
        return runEntity(entity, task, null);
    }

    public ScheduledHandle runEntityDelayed(Entity entity, Runnable task, Runnable retired, long delayTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, delayTicks);
        ScheduledTask scheduled = entity.getScheduler().runDelayed(plugin, ignored -> task.run(), retired, safeDelay);
        return scheduled == null ? ScheduledHandle.NOOP : track(scheduled);
    }

    public ScheduledHandle runEntityTimer(Entity entity, Runnable task, Runnable retired, long initialDelayTicks, long periodTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, initialDelayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        ScheduledTask scheduled = entity.getScheduler().runAtFixedRate(plugin, ignored -> task.run(), retired, safeDelay, safePeriod);
        return scheduled == null ? ScheduledHandle.NOOP : track(scheduled);
    }

    public ScheduledHandle runAsync(Runnable task) {
        Objects.requireNonNull(task, "task");
        return track(Bukkit.getAsyncScheduler().runNow(plugin, ignored -> task.run()));
    }

    public ScheduledHandle runAsyncDelayed(Runnable task, long delay, TimeUnit unit) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(unit, "unit");
        long safeDelay = Math.max(1L, delay);
        return track(Bukkit.getAsyncScheduler().runDelayed(plugin, ignored -> task.run(), safeDelay, unit));
    }

    public ScheduledHandle runAsyncTimer(Runnable task, long initialDelay, long period, TimeUnit unit) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(unit, "unit");
        long safeDelay = Math.max(1L, initialDelay);
        long safePeriod = Math.max(1L, period);
        return track(Bukkit.getAsyncScheduler().runAtFixedRate(plugin, ignored -> task.run(), safeDelay, safePeriod, unit));
    }

    public CompletableFuture<Boolean> teleportAsync(Entity entity, Location destination) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(destination, "destination");
        return entity.teleportAsync(destination);
    }

    public void cancelAll() {
        for (ScheduledHandle handle : tracked) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // Best-effort shutdown cleanup
            }
        }
        tracked.clear();
    }

    public int activeTrackedCount() {
        tracked.removeIf(ScheduledHandle::isCancelled);
        return tracked.size();
    }

    private ScheduledHandle track(ScheduledTask raw) {
        if (raw == null) {
            return ScheduledHandle.NOOP;
        }
        AtomicBoolean cancelled = new AtomicBoolean(false);
        ScheduledHandle handle = new ScheduledHandle() {
            @Override
            public void cancel() {
                if (cancelled.compareAndSet(false, true)) {
                    raw.cancel();
                    tracked.remove(this);
                }
            }

            @Override
            public boolean isCancelled() {
                return cancelled.get() || raw.isCancelled();
            }
        };
        tracked.add(handle);
        return handle;
    }
}
