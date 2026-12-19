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
import java.util.concurrent.atomic.AtomicReference;

/**
 * Folia-native scheduler abstraction using Paper's GlobalRegionScheduler, RegionScheduler,
 * EntityScheduler, and AsyncScheduler. Automatically prunes completed one-shot handles so
 * long-running servers never accumulate handle/closure leaks.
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
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getGlobalRegionScheduler().run(plugin, ignored -> runOneShot(task, ref));
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runGlobalDelayed(Runnable task, long delayTicks) {
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, delayTicks);
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getGlobalRegionScheduler().runDelayed(plugin, ignored -> runOneShot(task, ref), safeDelay);
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runGlobalTimer(Runnable task, long initialDelayTicks, long periodTicks) {
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, initialDelayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        return trackRepeating(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, ignored -> task.run(), safeDelay, safePeriod));
    }

    public ScheduledHandle runRegion(Location location, Runnable task) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(task, "task");
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getRegionScheduler().run(plugin, location, ignored -> runOneShot(task, ref));
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runRegion(World world, int chunkX, int chunkZ, Runnable task) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(task, "task");
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ, ignored -> runOneShot(task, ref));
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runRegionDelayed(Location location, Runnable task, long delayTicks) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, delayTicks);
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getRegionScheduler().runDelayed(plugin, location, ignored -> runOneShot(task, ref), safeDelay);
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runEntity(Entity entity, Runnable task, Runnable retired) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask scheduled = entity.getScheduler().run(
                plugin,
                ignored -> runOneShot(task, ref),
                wrapRetired(retired, ref)
        );
        return trackOneShot(scheduled, ref);
    }

    public ScheduledHandle runEntity(Entity entity, Runnable task) {
        return runEntity(entity, task, null);
    }

    public ScheduledHandle runEntityDelayed(Entity entity, Runnable task, Runnable retired, long delayTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, delayTicks);
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask scheduled = entity.getScheduler().runDelayed(
                plugin,
                ignored -> runOneShot(task, ref),
                wrapRetired(retired, ref),
                safeDelay
        );
        return trackOneShot(scheduled, ref);
    }

    public ScheduledHandle runEntityTimer(Entity entity, Runnable task, Runnable retired, long initialDelayTicks, long periodTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(task, "task");
        long safeDelay = Math.max(1L, initialDelayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask scheduled = entity.getScheduler().runAtFixedRate(
                plugin,
                ignored -> task.run(),
                wrapRetired(retired, ref),
                safeDelay,
                safePeriod
        );
        ScheduledHandle handle = trackRepeating(scheduled);
        ref.set(handle);
        return handle;
    }

    public ScheduledHandle runAsync(Runnable task) {
        Objects.requireNonNull(task, "task");
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getAsyncScheduler().runNow(plugin, ignored -> runOneShot(task, ref));
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runAsyncDelayed(Runnable task, long delay, TimeUnit unit) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(unit, "unit");
        long safeDelay = Math.max(1L, delay);
        AtomicReference<ScheduledHandle> ref = new AtomicReference<>();
        ScheduledTask raw = Bukkit.getAsyncScheduler().runDelayed(plugin, ignored -> runOneShot(task, ref), safeDelay, unit);
        return trackOneShot(raw, ref);
    }

    public ScheduledHandle runAsyncTimer(Runnable task, long initialDelay, long period, TimeUnit unit) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(unit, "unit");
        long safeDelay = Math.max(1L, initialDelay);
        long safePeriod = Math.max(1L, period);
        return trackRepeating(Bukkit.getAsyncScheduler().runAtFixedRate(plugin, ignored -> task.run(), safeDelay, safePeriod, unit));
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

    private void runOneShot(Runnable task, AtomicReference<ScheduledHandle> ref) {
        try {
            task.run();
        } finally {
            ScheduledHandle handle = ref.get();
            if (handle != null) {
                tracked.remove(handle);
            }
        }
    }

    private Runnable wrapRetired(Runnable retired, AtomicReference<ScheduledHandle> ref) {
        return () -> {
            ScheduledHandle handle = ref.get();
            if (handle != null) {
                tracked.remove(handle);
            }
            if (retired != null) {
                retired.run();
            }
        };
    }

    private ScheduledHandle trackOneShot(ScheduledTask raw, AtomicReference<ScheduledHandle> ref) {
        if (raw == null) {
            return ScheduledHandle.NOOP;
        }
        ScheduledHandle handle = wrap(raw);
        ref.set(handle);
        if (!raw.isCancelled()) {
            tracked.add(handle);
        }
        return handle;
    }

    private ScheduledHandle trackRepeating(ScheduledTask raw) {
        if (raw == null) {
            return ScheduledHandle.NOOP;
        }
        ScheduledHandle handle = wrap(raw);
        tracked.add(handle);
        return handle;
    }

    private ScheduledHandle wrap(ScheduledTask raw) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        return new ScheduledHandle() {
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
    }
}
