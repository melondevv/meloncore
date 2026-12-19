package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * YAML-only persistence for kit templates stored in {@code data/kits.yml}.
 * Full Bukkit {@link ItemStack} serialization preserves enchantments, lore, PDC, and meta.
 */
public final class KitRepository {

    public static final int SCHEMA_VERSION = 1;

    private final Path path;
    private final YamlFileStore storage;
    private final Logger logger;
    private final Map<String, KitDefinition> kits = new ConcurrentHashMap<>();

    public KitRepository(Path path, YamlFileStore storage, Logger logger) {
        this.path = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
        this.storage = Objects.requireNonNull(storage, "storage");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public Path path() {
        return path;
    }

    public void load(KitSettings settings, boolean seedDefaultsIfUnseeded) {
        Objects.requireNonNull(settings, "settings");
        YamlConfiguration yaml = storage.loadSafe(path);
        kits.clear();

        ConfigurationSection root = yaml.getConfigurationSection("kits");
        if (root != null) {
            for (String rawKey : root.getKeys(false)) {
                String base = "kits." + rawKey;
                if (!yaml.isConfigurationSection(base)) {
                    continue;
                }
                Optional<String> normalized = KitId.normalize(rawKey);
                if (normalized.isEmpty()) {
                    logger.warning("[Kits] Skipping kit with unusable id '" + rawKey + "' in data/kits.yml.");
                    continue;
                }
                try {
                    String displayName = yaml.getString(base + ".display-name", "");
                    String icon = yaml.getString(base + ".icon", settings.defaultIcon());
                    long cooldown = readLong(yaml, base + ".cooldown-seconds", settings.defaultCooldownSeconds());
                    boolean permissionRequired = readBoolean(yaml, base + ".permission-required",
                            settings.defaultPermissionRequired());
                    List<ItemStack> items = readItems(yaml, base + ".items");
                    KitDefinition definition = new KitDefinition(
                            normalized.get(), displayName, icon, cooldown, permissionRequired, items);
                    kits.put(definition.id(), definition);
                } catch (RuntimeException ex) {
                    logger.warning("[Kits] Skipping malformed kit entry '" + rawKey + "': " + ex.getMessage());
                }
            }
        } else if (yaml.contains("kits") && !yaml.isConfigurationSection("kits")) {
            logger.warning("[Kits] 'kits' in data/kits.yml is not a mapping; ignoring malformed section.");
        }

        boolean seeded = yaml.getBoolean("seeded", false);
        if (seedDefaultsIfUnseeded && !seeded && kits.isEmpty()) {
            for (KitDefinition definition : DefaultKits.create()) {
                kits.put(definition.id(), definition);
            }
            yaml.set("seeded", true);
            save();
        }
    }

    public List<KitDefinition> all() {
        return kits.values().stream()
                .sorted(Comparator.comparing(KitDefinition::id))
                .toList();
    }

    public Optional<KitDefinition> find(String rawId) {
        Optional<String> normalized = KitId.normalize(rawId);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(kits.get(normalized.get()));
    }

    public boolean exists(String rawId) {
        return find(rawId).isPresent();
    }

    public int count() {
        return kits.size();
    }

    public void put(KitDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        kits.put(definition.id(), definition);
    }

    public boolean remove(String rawId) {
        Optional<String> normalized = KitId.normalize(rawId);
        if (normalized.isEmpty()) {
            return false;
        }
        return kits.remove(normalized.get()) != null;
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", SCHEMA_VERSION);
        yaml.set("seeded", true);
        for (KitDefinition kit : all()) {
            String base = "kits." + kit.id();
            yaml.set(base + ".display-name", kit.displayName());
            yaml.set(base + ".icon", kit.iconMaterial());
            yaml.set(base + ".cooldown-seconds", kit.cooldownSeconds());
            yaml.set(base + ".permission-required", kit.permissionRequired());
            yaml.set(base + ".items", kit.items());
        }
        storage.saveAsync(path, yaml);
    }

    private static List<ItemStack> readItems(YamlConfiguration yaml, String path) {
        List<ItemStack> items = new ArrayList<>();
        List<?> rawList = yaml.getList(path);
        if (rawList != null) {
            for (Object raw : rawList) {
                ItemStack stack = coerceItem(raw);
                if (stack != null && !stack.getType().isAir()) {
                    items.add(stack.clone());
                }
            }
        } else {
            ItemStack single = coerceItem(yaml.get(path));
            if (single != null && !single.getType().isAir()) {
                items.add(single.clone());
            }
        }
        return items;
    }

    private static ItemStack coerceItem(Object raw) {
        if (raw instanceof ItemStack stack) {
            return stack;
        }
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> typed = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    typed.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            try {
                return ItemStack.deserialize(typed);
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean readBoolean(YamlConfiguration yaml, String path, boolean fallback) {
        Object raw = yaml.get(path);
        return raw instanceof Boolean value ? value : fallback;
    }

    private static long readLong(YamlConfiguration yaml, String path, long fallback) {
        Object raw = yaml.get(path);
        if (raw instanceof Number number) {
            return number.longValue();
        }
        return fallback;
    }
}
