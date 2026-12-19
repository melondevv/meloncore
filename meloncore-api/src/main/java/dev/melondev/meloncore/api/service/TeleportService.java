package dev.melondev.meloncore.api.service;

import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.WarpRecord;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface TeleportService {

    Collection<HomeRecord> homes(UUID playerId);

    Optional<HomeRecord> home(UUID playerId, String name);

    boolean setHome(UUID playerId, String name, Location location);

    boolean deleteHome(UUID playerId, String name);

    Collection<WarpRecord> warps();

    Optional<WarpRecord> warp(String name);

    Optional<Location> spawnLocation();

    Optional<Location> lastLocation(UUID playerId);

    CompletableFuture<Boolean> teleportSafe(Player player, Location target, String cause);
}
