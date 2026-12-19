package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;

import dev.melondev.meloncore.modules.customcontent.AltarDefinition.Reward;

/**
 * YAML-backed registry of configured altar locations, recipes, rewards and particle colors.
 */
public class AltarRegistry {

    private final YamlFileStore storage;
    private final Path file;
    private final Logger logger;
    private final YamlConfiguration yaml = new YamlConfiguration();
    private final Map<String, AltarDefinition> altars = new LinkedHashMap<>();

    public AltarRegistry(YamlFileStore storage, Path file, Logger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.file = Objects.requireNonNull(file, "file");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public static boolean isValidId(String id) {
        return id != null && id.matches("^[a-z0-9][a-z0-9_-]{0,47}$");
    }

    public synchronized void load() {
        altars.clear();
        YamlConfiguration loaded = storage.loadSafe(file);
        try {
            yaml.loadFromString(loaded.saveToString());
        } catch (Exception ignored) {
            // Fall back to a clean YAML document when a malformed snapshot cannot be copied.
        }
        if (!yaml.contains("schema-version")) {
            yaml.set("schema-version", 1);
        }
        ConfigurationSection root = yaml.getConfigurationSection("altars");
        if (root == null) {
            return;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(id);
            if (section == null) {
                continue;
            }
            try {
                AltarDefinition definition = parse(id.toLowerCase(Locale.ROOT), section);
                altars.put(definition.id(), definition);
            } catch (RuntimeException ex) {
                logger.warning("[MelonCore/CustomContent] Skipping invalid altar '" + id + "': " + ex.getMessage());
            }
        }
    }

    public synchronized Set<String> ids() {
        return Collections.unmodifiableSet(Set.copyOf(altars.keySet()));
    }

    public synchronized List<AltarDefinition> all() {
        return List.copyOf(altars.values());
    }

    public synchronized AltarDefinition get(String id) {
        return id == null ? null : altars.get(id.toLowerCase(Locale.ROOT));
    }

    public synchronized AltarDefinition findAt(String worldName, int x, int y, int z) {
        for (AltarDefinition altar : altars.values()) {
            if (altar.matchesBlock(worldName, x, y, z)) {
                return altar;
            }
        }
        return null;
    }

    public synchronized void put(AltarDefinition altar) {
        Objects.requireNonNull(altar, "altar");
        altars.put(altar.id(), altar);
        writeYaml(altar);
        storage.saveAsync(file, yaml);
    }

    public synchronized boolean remove(String id) {
        String key = id == null ? "" : id.toLowerCase(Locale.ROOT);
        AltarDefinition removed = altars.remove(key);
        if (removed == null) {
            return false;
        }
        yaml.set("altars." + key, null);
        storage.saveAsync(file, yaml);
        return true;
    }

    public synchronized void save() {
        storage.saveAsync(file, yaml);
    }

    private void writeYaml(AltarDefinition altar) {
        String base = "altars." + altar.id();
        yaml.set(base + ".location.world", altar.worldName());
        yaml.set(base + ".location.x", altar.x());
        yaml.set(base + ".location.y", altar.y());
        yaml.set(base + ".location.z", altar.z());
        yaml.set(base + ".block", altar.blockType().name());
        yaml.set(base + ".duration-seconds", altar.durationSeconds());
        yaml.set(base + ".particle-color", altar.particleColor());
        yaml.set(base + ".broadcast", altar.broadcast());
        if (altar.permission().isBlank()) {
            yaml.set(base + ".permission", null);
        } else {
            yaml.set(base + ".permission", altar.permission());
        }
        yaml.set(base + ".ingredients", null);
        ConfigurationSection ing = yaml.createSection(base + ".ingredients");
        for (AltarIngredient ingredient : altar.ingredients()) {
            ing.set(ingredient.material().name(), ingredient.amount());
        }
        yaml.set(base + ".reward", null);
        ConfigurationSection reward = yaml.createSection(base + ".reward");
        if (altar.reward().isCustom()) {
            reward.set("custom-item", altar.reward().customItemId());
        } else {
            reward.set("material", altar.reward().material().name());
        }
        reward.set("amount", altar.reward().amount());
    }

    private AltarDefinition parse(String id, ConfigurationSection section) {
        ConfigurationSection loc = section.getConfigurationSection("location");
        if (loc == null) {
            throw new IllegalArgumentException("Missing location section");
        }
        String world = loc.getString("world");
        if (world == null || world.isBlank()) {
            throw new IllegalArgumentException("Missing location.world");
        }
        double x = loc.getDouble("x");
        double y = loc.getDouble("y");
        double z = loc.getDouble("z");

        Material block = Material.ENCHANTING_TABLE;
        String blockRaw = section.getString("block");
        if (blockRaw != null && !blockRaw.isBlank()) {
            Material parsed = Material.matchMaterial(blockRaw);
            if (!MaterialChecks.isAirLike(parsed)) {
                block = parsed;
            }
        }
        int duration = Math.max(1, section.getInt("duration-seconds", 10));
        String particleColor = section.getString("particle-color", "#5CE65C");
        boolean broadcast = section.getBoolean("broadcast", true);
        String permission = section.getString("permission", "");

        List<AltarIngredient> ingredients = parseIngredients(section.get("ingredients"));
        ConfigurationSection rewardSection = section.getConfigurationSection("reward");
        if (rewardSection == null) {
            throw new IllegalArgumentException("Missing reward section");
        }
        String customId = rewardSection.getString("custom-item");
        Material rewardMaterial = null;
        if (customId == null || customId.isBlank()) {
            customId = null;
            String matRaw = rewardSection.getString("material");
            if (matRaw == null || matRaw.isBlank()) {
                throw new IllegalArgumentException("Reward needs material or custom-item");
            }
            rewardMaterial = Material.matchMaterial(matRaw);
            if (MaterialChecks.isAirLike(rewardMaterial)) {
                throw new IllegalArgumentException("Unknown reward material: " + matRaw);
            }
        }
        int amount = Math.max(1, rewardSection.getInt("amount", 1));
        Reward reward = new Reward(rewardMaterial, customId, amount);
        return new AltarDefinition(id, world, x, y, z, block, duration, particleColor, ingredients, reward, broadcast, permission);
    }

    public static List<AltarIngredient> parseIngredients(Object raw) {
        List<AltarIngredient> list = new ArrayList<>();
        if (raw instanceof ConfigurationSection section) {
            for (String key : section.getKeys(false)) {
                addIngredient(list, key, section.getInt(key, 0));
            }
        } else if (raw instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() == null) {
                    continue;
                }
                Object value = entry.getValue();
                int amount = value instanceof Number number ? number.intValue() : 0;
                addIngredient(list, String.valueOf(entry.getKey()), amount);
            }
        } else if (raw instanceof List<?> listRaw) {
            for (Object element : listRaw) {
                if (element instanceof String s) {
                    addIngredient(list, s, 1);
                } else if (element instanceof Map<?, ?> map) {
                    Object mat = map.get("material");
                    Object amountRaw = map.get("amount");
                    int amount = amountRaw instanceof Number n ? n.intValue() : 1;
                    if (mat != null) {
                        addIngredient(list, String.valueOf(mat), amount);
                    }
                } else if (element instanceof ConfigurationSection sec) {
                    addIngredient(list, sec.getString("material", ""), sec.getInt("amount", 1));
                }
            }
        }
        return list;
    }

    private static void addIngredient(List<AltarIngredient> list, String materialRaw, int amount) {
        if (materialRaw == null || materialRaw.isBlank() || amount <= 0) {
            throw new IllegalArgumentException("Invalid ingredient entry: " + materialRaw + " x" + amount);
        }
        Material material = Material.matchMaterial(materialRaw);
        if (MaterialChecks.isAirLike(material)) {
            throw new IllegalArgumentException("Unknown ingredient material: " + materialRaw);
        }
        list.add(new AltarIngredient(material, amount));
    }
}
