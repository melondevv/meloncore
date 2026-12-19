package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * YAML-persisted global spawn point stored at {@code data/spawn.yml}.
 */
public final class SpawnStore {

    public record SpawnPoint(String worldName, double x, double y, double z, float yaw, float pitch) {
        public SpawnPoint {
            Objects.requireNonNull(worldName, "worldName");
        }
    }

    private final YamlFileStore fileStore;
    private final Path file;
    private volatile SpawnPoint point;

    public SpawnStore(YamlFileStore fileStore, Path file) {
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.file = Objects.requireNonNull(file, "file");
        load();
    }

    public void load() {
        YamlConfiguration yaml = fileStore.loadSafe(file);
        ConfigurationSection section = yaml.getConfigurationSection("spawn");
        if (section == null) {
            this.point = null;
            return;
        }
        String worldName = section.getString("world");
        if (worldName == null || worldName.isBlank()) {
            this.point = null;
            return;
        }
        this.point = new SpawnPoint(
                worldName,
                section.getDouble("x"),
                section.getDouble("y"),
                section.getDouble("z"),
                (float) section.getDouble("yaw"),
                (float) section.getDouble("pitch")
        );
    }

    public Optional<SpawnPoint> point() {
        return Optional.ofNullable(point);
    }

    public boolean save(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        SpawnPoint saved = new SpawnPoint(
                location.getWorld().getName(),
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw(),
                location.getPitch()
        );
        this.point = saved;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", 1);
        yaml.set("spawn.world", saved.worldName());
        yaml.set("spawn.x", saved.x());
        yaml.set("spawn.y", saved.y());
        yaml.set("spawn.z", saved.z());
        yaml.set("spawn.yaw", saved.yaw());
        yaml.set("spawn.pitch", saved.pitch());
        fileStore.saveAsync(file, yaml);
        return true;
    }

    public Optional<Location> location() {
        SpawnPoint current = point;
        if (current == null || Bukkit.getServer() == null) {
            return Optional.empty();
        }
        World world = Bukkit.getWorld(current.worldName());
        if (world == null) {
            return Optional.empty();
        }
        return Optional.of(new Location(world, current.x(), current.y(), current.z(), current.yaw(), current.pitch()));
    }
}
