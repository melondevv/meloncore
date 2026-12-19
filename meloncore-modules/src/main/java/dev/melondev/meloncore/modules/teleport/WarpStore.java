package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.WarpRecord;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * YAML-persisted warp registry stored at {@code data/warps.yml}.
 * Mutations serialize a snapshot on the calling thread and enqueue an ordered atomic async save.
 */
public final class WarpStore {

    private final YamlFileStore fileStore;
    private final Path file;
    private final Map<String, WarpRecord> warps = new LinkedHashMap<>();

    public WarpStore(YamlFileStore fileStore, Path file) {
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.file = Objects.requireNonNull(file, "file");
        load();
    }

    public synchronized void load() {
        warps.clear();
        YamlConfiguration yaml = fileStore.loadSafe(file);
        ConfigurationSection root = yaml.getConfigurationSection("warps");
        if (root == null) {
            return;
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
            String name = parsed.get();
            String permission = section.getString("permission", "");
            if (permission == null) {
                permission = "";
            }
            String icon = section.getString("icon", "ENDER_PEARL");
            if (icon == null || icon.isBlank()) {
                icon = "ENDER_PEARL";
            }
            Instant createdAt = parseInstant(section.getString("created-at"));
            warps.put(name, new WarpRecord(
                    name,
                    worldName,
                    section.getDouble("x"),
                    section.getDouble("y"),
                    section.getDouble("z"),
                    (float) section.getDouble("yaw"),
                    (float) section.getDouble("pitch"),
                    permission,
                    icon,
                    createdAt
            ));
        }
    }

    public synchronized Collection<WarpRecord> all() {
        return List.copyOf(warps.values());
    }

    public synchronized Optional<WarpRecord> find(String rawName) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(warps.get(parsed.get()));
    }

    public synchronized boolean put(WarpRecord record) {
        Objects.requireNonNull(record, "record");
        Optional<String> parsed = TeleportNames.parseName(record.name());
        if (parsed.isEmpty() || record.worldName().isBlank()) {
            return false;
        }
        String name = parsed.get();
        WarpRecord canonical = record.name().equals(name) ? record : new WarpRecord(
                name, record.worldName(), record.x(), record.y(), record.z(),
                record.yaw(), record.pitch(), record.permission(), record.iconMaterial(), record.createdAt()
        );
        warps.put(name, canonical);
        persist();
        return true;
    }

    public synchronized boolean remove(String rawName) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            return false;
        }
        WarpRecord removed = warps.remove(parsed.get());
        if (removed == null) {
            return false;
        }
        persist();
        return true;
    }

    private void persist() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", 1);
        for (Map.Entry<String, WarpRecord> entry : warps.entrySet()) {
            WarpRecord warp = entry.getValue();
            String base = "warps." + entry.getKey() + ".";
            yaml.set(base + "world", warp.worldName());
            yaml.set(base + "x", warp.x());
            yaml.set(base + "y", warp.y());
            yaml.set(base + "z", warp.z());
            yaml.set(base + "yaw", warp.yaw());
            yaml.set(base + "pitch", warp.pitch());
            yaml.set(base + "permission", warp.permission() == null ? "" : warp.permission());
            yaml.set(base + "icon", warp.iconMaterial() == null ? "ENDER_PEARL" : warp.iconMaterial());
            yaml.set(base + "created-at", warp.createdAt().toString());
        }
        fileStore.saveAsync(file, yaml);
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
