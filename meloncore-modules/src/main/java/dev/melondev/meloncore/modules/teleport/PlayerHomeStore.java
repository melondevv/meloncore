package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Persists player homes inside {@code players/<uuid>.yml} under {@code homes.<name>.*}
 * using the core {@link PlayerDataRepository} atomic async save pipeline.
 */
public final class PlayerHomeStore {

    public enum SetResult {
        SUCCESS,
        INVALID_NAME,
        INVALID_LOCATION,
        BLOCKED_WORLD,
        LIMIT_REACHED
    }

    private final PlayerDataRepository playerData;
    private final Supplier<TeleportConfig> configSupplier;

    public PlayerHomeStore(PlayerDataRepository playerData, Supplier<TeleportConfig> configSupplier) {
        this.playerData = Objects.requireNonNull(playerData, "playerData");
        this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
    }

    public List<HomeRecord> homes(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        YamlConfiguration yaml = playerData.getOrLoad(playerId);
        List<HomeRecord> result = new ArrayList<>();
        synchronized (yaml) {
            ConfigurationSection root = yaml.getConfigurationSection("homes");
            if (root == null) {
                return List.of();
            }
            for (String rawName : root.getKeys(false)) {
                Optional<String> parsed = TeleportNames.parseName(rawName);
                if (parsed.isEmpty()) {
                    continue;
                }
                ConfigurationSection section = root.getConfigurationSection(rawName);
                if (section == null) {
                    continue;
                }
                String worldName = section.getString("world");
                if (worldName == null || worldName.isBlank()) {
                    continue;
                }
                result.add(new HomeRecord(
                        playerId,
                        parsed.get(),
                        worldName,
                        section.getDouble("x"),
                        section.getDouble("y"),
                        section.getDouble("z"),
                        (float) section.getDouble("yaw"),
                        (float) section.getDouble("pitch"),
                        parseInstant(section.getString("created-at"))
                ));
            }
        }
        return List.copyOf(result);
    }

    public Optional<HomeRecord> home(UUID playerId, String rawName) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        String name = parsed.get();
        return homes(playerId).stream().filter(home -> home.name().equals(name)).findFirst();
    }

    public SetResult setHome(UUID playerId, String rawName, Location location, boolean bypassLimit) {
        Objects.requireNonNull(playerId, "playerId");
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            return SetResult.INVALID_NAME;
        }
        if (location == null) {
            return SetResult.INVALID_LOCATION;
        }
        World world = location.getWorld();
        if (world == null) {
            return SetResult.INVALID_LOCATION;
        }
        TeleportConfig config = configSupplier.get();
        String worldName = world.getName();
        if (config.isWorldBlocked(worldName)) {
            return SetResult.BLOCKED_WORLD;
        }
        String name = parsed.get();
        AtomicReference<SetResult> outcome = new AtomicReference<>(SetResult.SUCCESS);
        playerData.updateAndSave(playerId, yaml -> {
            if (yaml.contains("homes") && !yaml.isConfigurationSection("homes")) {
                yaml.set("homes", null);
            }
            ConfigurationSection homes = yaml.getConfigurationSection("homes");
            boolean exists = homes != null && homes.contains(name);
            int count = homes == null ? 0 : homes.getKeys(false).size();
            if (!exists && !bypassLimit && count >= config.maxHomes()) {
                outcome.set(SetResult.LIMIT_REACHED);
                return;
            }
            String base = "homes." + name + ".";
            Instant createdAt = Instant.now();
            if (exists) {
                Instant storedCreatedAt = parseInstant(homes.getString(name + ".created-at"));
                if (!storedCreatedAt.equals(Instant.EPOCH)) {
                    createdAt = storedCreatedAt;
                }
            }
            yaml.set(base + "world", worldName);
            yaml.set(base + "x", location.getX());
            yaml.set(base + "y", location.getY());
            yaml.set(base + "z", location.getZ());
            yaml.set(base + "yaw", location.getYaw());
            yaml.set(base + "pitch", location.getPitch());
            yaml.set(base + "created-at", createdAt.toString());
        });
        return outcome.get();
    }

    public boolean deleteHome(UUID playerId, String rawName) {
        Objects.requireNonNull(playerId, "playerId");
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            return false;
        }
        String name = parsed.get();
        if (home(playerId, name).isEmpty()) {
            return false;
        }
        AtomicReference<Boolean> removed = new AtomicReference<>(false);
        playerData.updateAndSave(playerId, yaml -> {
            if (yaml.contains("homes") && !yaml.isConfigurationSection("homes")) {
                return;
            }
            ConfigurationSection homes = yaml.getConfigurationSection("homes");
            if (homes == null || !homes.contains(name)) {
                return;
            }
            yaml.set("homes." + name, null);
            ConfigurationSection remaining = yaml.getConfigurationSection("homes");
            if (remaining == null || remaining.getKeys(false).isEmpty()) {
                yaml.set("homes", null);
            }
            removed.set(true);
        });
        return removed.get();
    }

    private static Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return Instant.EPOCH;
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ignored) {
            return Instant.EPOCH;
        }
    }
}
