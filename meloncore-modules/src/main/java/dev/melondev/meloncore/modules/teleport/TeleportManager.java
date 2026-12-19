package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.event.MelonTeleportEvent;
import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.WarpRecord;
import dev.melondev.meloncore.api.service.TeleportService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Runtime teleport service: player homes, persisted warps/spawn, bounded {@code /back} history,
 * and event-aware async teleportation.
 */
public final class TeleportManager implements TeleportService {

    private static final int MAX_BACK_ENTRIES = 4096;

    private final PlayerHomeStore homeStore;
    private final WarpStore warpStore;
    private final SpawnStore spawnStore;
    private final BackLocationTracker backLocations;
    private final PlatformScheduler scheduler;
    private final TeleportEventDispatcher eventDispatcher;
    private volatile TeleportConfig config;

    public TeleportManager(
            PlayerDataRepository playerData,
            YamlFileStore fileStore,
            Path dataDir,
            PlatformScheduler scheduler,
            TeleportEventDispatcher eventDispatcher,
            TeleportConfig config
    ) {
        Objects.requireNonNull(playerData, "playerData");
        Objects.requireNonNull(fileStore, "fileStore");
        Objects.requireNonNull(dataDir, "dataDir");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.eventDispatcher = Objects.requireNonNull(eventDispatcher, "eventDispatcher");
        this.config = Objects.requireNonNull(config, "config");
        this.homeStore = new PlayerHomeStore(playerData, () -> this.config);
        this.warpStore = new WarpStore(fileStore, dataDir.resolve("warps.yml"));
        this.spawnStore = new SpawnStore(fileStore, dataDir.resolve("spawn.yml"));
        this.backLocations = new BackLocationTracker(MAX_BACK_ENTRIES);
    }

    public TeleportConfig config() {
        return config;
    }

    public void setConfig(TeleportConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    public void reloadPersistentStores() {
        warpStore.load();
        spawnStore.load();
    }

    @Override
    public Collection<HomeRecord> homes(UUID playerId) {
        return homeStore.homes(playerId);
    }

    @Override
    public Optional<HomeRecord> home(UUID playerId, String name) {
        return homeStore.home(playerId, name);
    }

    public PlayerHomeStore.SetResult trySetHome(UUID playerId, String name, Location location, boolean bypassLimit) {
        return homeStore.setHome(playerId, name, location, bypassLimit);
    }

    @Override
    public boolean setHome(UUID playerId, String name, Location location) {
        return homeStore.setHome(playerId, name, location, false) == PlayerHomeStore.SetResult.SUCCESS;
    }

    @Override
    public boolean deleteHome(UUID playerId, String name) {
        return homeStore.deleteHome(playerId, name);
    }

    @Override
    public Collection<WarpRecord> warps() {
        return warpStore.all();
    }

    @Override
    public Optional<WarpRecord> warp(String name) {
        return warpStore.find(name);
    }

    public boolean setWarp(String rawName, Location location, String permission, String iconMaterial) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty() || location == null || location.getWorld() == null) {
            return false;
        }
        String trimmedPermission = permission == null ? "" : permission.trim();
        if (!TeleportNames.isValidPermission(trimmedPermission)) {
            return false;
        }
        String icon = iconMaterial == null || iconMaterial.isBlank()
                ? "ENDER_PEARL"
                : iconMaterial.trim().toUpperCase(Locale.ROOT);
        if (!TeleportNames.isValidMaterialKey(icon)) {
            return false;
        }
        WarpRecord record = new WarpRecord(
                parsed.get(),
                location.getWorld().getName(),
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw(),
                location.getPitch(),
                trimmedPermission,
                icon,
                Instant.now()
        );
        return warpStore.put(record);
    }

    public boolean deleteWarp(String rawName) {
        return warpStore.remove(rawName);
    }

    public boolean setSpawn(Location location) {
        return spawnStore.save(location);
    }

    @Override
    public Optional<Location> spawnLocation() {
        return spawnStore.location();
    }

    @Override
    public Optional<Location> lastLocation(UUID playerId) {
        return backLocations.peek(playerId);
    }

    public void recordBack(UUID playerId, Location location) {
        backLocations.record(playerId, location);
    }

    public boolean consumeBackIfMatches(UUID playerId, Location expected) {
        return backLocations.consumeIfMatches(playerId, expected);
    }

    public Optional<Location> consumeBack(UUID playerId) {
        return backLocations.consume(playerId);
    }

    public void clearPlayerBack(UUID playerId) {
        backLocations.clear(playerId);
    }

    public void clearAllBack() {
        backLocations.clearAll();
    }

    public BackLocationTracker backTracker() {
        return backLocations;
    }

    @Override
    public CompletableFuture<Boolean> teleportSafe(Player player, Location target, String cause) {
        return teleportInternal(player, target, cause, true);
    }

    /**
     * Teleports without altering the player's {@code /back} destination (used by {@code /back} itself).
     */
    public CompletableFuture<Boolean> teleportRaw(Player player, Location target, String cause) {
        return teleportInternal(player, target, cause, false);
    }

    private CompletableFuture<Boolean> teleportInternal(
            Player player,
            Location target,
            String cause,
            boolean recordBack
    ) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(cause, "cause");
        if (target.getWorld() == null) {
            return CompletableFuture.completedFuture(false);
        }

        Location from = player.getLocation();
        MelonTeleportEvent event = new MelonTeleportEvent(player, from, target, cause);
        boolean allowed;
        try {
            allowed = eventDispatcher.dispatch(event) && !event.isCancelled();
        } catch (RuntimeException ex) {
            allowed = false;
        }
        if (!allowed) {
            return CompletableFuture.completedFuture(false);
        }

        Location destination = event.getDestination();
        if (destination.getWorld() == null) {
            return CompletableFuture.completedFuture(false);
        }

        UUID playerId = player.getUniqueId();
        Optional<Location> previousBack = recordBack ? backLocations.peek(playerId) : Optional.empty();
        if (recordBack) {
            backLocations.record(playerId, from);
        }

        CompletableFuture<Boolean> teleportFuture;
        try {
            teleportFuture = scheduler.teleportAsync(player, destination);
        } catch (RuntimeException ex) {
            teleportFuture = CompletableFuture.completedFuture(false);
        }
        if (teleportFuture == null) {
            teleportFuture = CompletableFuture.completedFuture(false);
        }

        return teleportFuture.handle((success, error) -> {
            boolean ok = error == null && Boolean.TRUE.equals(success);
            if (recordBack && !ok) {
                if (previousBack.isPresent()) {
                    backLocations.record(playerId, previousBack.get());
                } else {
                    backLocations.clear(playerId);
                }
            }
            return ok;
        });
    }
}
