package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Registry and YAML persistence for PDC-tagged custom items. Identification relies solely on
 * the persistent {@code meloncore:custom_item_id} tag, never on display names or lore.
 */
public class CustomItemRegistry {

    public static final NamespacedKey CUSTOM_ITEM_KEY = new NamespacedKey("meloncore", "custom_item_id");

    private final YamlFileStore storage;
    private final Path file;
    private final Logger logger;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final YamlConfiguration yaml = new YamlConfiguration();
    private final Map<String, CustomItemDefinition> items = new LinkedHashMap<>();
    private int maxAmount;

    public CustomItemRegistry(YamlFileStore storage, Path file, int maxAmount, Logger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.file = Objects.requireNonNull(file, "file");
        this.maxAmount = Math.max(1, Math.min(64, maxAmount));
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public static boolean isValidId(String id) {
        return id != null && id.matches("^[a-z0-9][a-z0-9_-]{0,47}$");
    }

    public synchronized void load() {
        items.clear();
        YamlConfiguration loaded = storage.loadSafe(file);
        try {
            yaml.loadFromString(loaded.saveToString());
        } catch (Exception ignored) {
            // Fall back to a clean YAML document when a malformed snapshot cannot be copied.
        }
        if (!yaml.contains("schema-version")) {
            yaml.set("schema-version", 1);
        }
        ConfigurationSection root = yaml.getConfigurationSection("items");
        if (root == null) {
            return;
        }
        for (String rawId : root.getKeys(false)) {
            String id = rawId.toLowerCase(Locale.ROOT).trim();
            if (!isValidId(id)) {
                logger.warning("[MelonCore/CustomContent] Skipping custom item with invalid id '" + rawId + "'.");
                continue;
            }
            ConfigurationSection section = root.getConfigurationSection(rawId);
            if (section == null) {
                continue;
            }
            CustomItemDefinition definition = parse(id, section);
            if (definition != null) {
                items.put(id, definition);
            }
        }
    }

    public synchronized void setMaxAmount(int maxAmount) {
        this.maxAmount = Math.max(1, Math.min(64, maxAmount));
    }

    public synchronized Set<String> ids() {
        return Collections.unmodifiableSet(Set.copyOf(items.keySet()));
    }

    public synchronized List<CustomItemDefinition> definitions() {
        return List.copyOf(items.values());
    }

    public synchronized Optional<CustomItemDefinition> get(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(items.get(id.toLowerCase(Locale.ROOT)));
    }

    public synchronized boolean exists(String id) {
        return id != null && items.containsKey(id.toLowerCase(Locale.ROOT));
    }

    public synchronized Optional<ItemStack> create(String id, int amount) {
        if (id == null || amount <= 0) {
            return Optional.empty();
        }
        CustomItemDefinition definition = items.get(id.toLowerCase(Locale.ROOT));
        if (definition == null) {
            return Optional.empty();
        }
        int safeAmount = Math.max(1, Math.min(maxAmount, amount));
        return build(definition, safeAmount);
    }

    public Optional<ItemStack> build(CustomItemDefinition definition, int amount) {
        if (definition == null) {
            return Optional.empty();
        }
        Material material = definition.material();
        if (MaterialChecks.isAirLike(material)) {
            return Optional.empty();
        }
        int safeAmount = Math.max(1, Math.min(maxAmount, amount));
        ItemStack stack;
        try {
            stack = new ItemStack(material, safeAmount);
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        meta.displayName(parse(definition.displayName()));
        if (!definition.lore().isEmpty()) {
            meta.lore(definition.lore().stream().map(this::parse).toList());
        }
        if (definition.glow()) {
            meta.setEnchantmentGlintOverride(true);
        }
        if (definition.unbreakable()) {
            meta.setUnbreakable(true);
            meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        }
        if (definition.customModelData() != null) {
            meta.setCustomModelData(definition.customModelData());
        }
        for (Map.Entry<String, Integer> entry : definition.enchantments().entrySet()) {
            Enchantment enchantment = resolveEnchantment(entry.getKey());
            if (enchantment != null) {
                meta.addEnchant(enchantment, entry.getValue(), true);
            }
        }
        meta.getPersistentDataContainer().set(CUSTOM_ITEM_KEY, PersistentDataType.STRING, definition.id());
        stack.setItemMeta(meta);
        return Optional.of(stack);
    }

    /**
     * Reads the persistent custom item id tag from any item stack, independent of its display name.
     */
    public static Optional<String> extractId(ItemStack item) {
        if (item == null || MaterialChecks.isAirLike(item.getType()) || !item.hasItemMeta()) {
            return Optional.empty();
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        String id = meta.getPersistentDataContainer().get(CUSTOM_ITEM_KEY, PersistentDataType.STRING);
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(id);
    }

    /**
     * Captures the currently held item as a named custom item definition and persists it.
     */
    public synchronized boolean saveHeldItem(String id, ItemStack held) {
        if (!isValidId(id) || held == null || MaterialChecks.isAirLike(held.getType()) || !held.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = held.getItemMeta();
        if (meta == null) {
            return false;
        }
        String key = id.toLowerCase(Locale.ROOT);
        String serializedName = meta.displayName() != null
                ? miniMessage.serialize(meta.displayName())
                : key;
        List<String> serializedLore = meta.lore() == null
                ? List.of()
                : meta.lore().stream().map(miniMessage::serialize).toList();
        boolean glow = Boolean.TRUE.equals(meta.getEnchantmentGlintOverride());
        boolean unbreakable = meta.isUnbreakable();
        Integer customModelData = meta.hasCustomModelData() ? meta.getCustomModelData() : null;
        Map<String, Integer> enchantments = new LinkedHashMap<>();
        for (Map.Entry<Enchantment, Integer> entry : meta.getEnchants().entrySet()) {
            enchantments.put(entry.getKey().getKey().toString(), entry.getValue());
        }

        CustomItemDefinition definition = new CustomItemDefinition(
                key, held.getType(), serializedName, serializedLore, glow, unbreakable, customModelData, enchantments);
        items.put(key, definition);

        String base = "items." + key;
        yaml.set("schema-version", 1);
        yaml.set(base + ".material", held.getType().name());
        yaml.set(base + ".display-name", serializedName);
        yaml.set(base + ".lore", serializedLore);
        yaml.set(base + ".glow", glow);
        yaml.set(base + ".unbreakable", unbreakable);
        yaml.set(base + ".custom-model-data", customModelData);
        yaml.set(base + ".enchantments", null);
        if (!enchantments.isEmpty()) {
            ConfigurationSection ench = yaml.createSection(base + ".enchantments");
            for (Map.Entry<String, Integer> entry : enchantments.entrySet()) {
                ench.set(entry.getKey(), entry.getValue());
            }
        }
        storage.saveAsync(file, yaml);
        return true;
    }

    public synchronized boolean delete(String id) {
        if (id == null) {
            return false;
        }
        String key = id.toLowerCase(Locale.ROOT);
        if (items.remove(key) == null) {
            return false;
        }
        yaml.set("items." + key, null);
        storage.saveAsync(file, yaml);
        return true;
    }

    public Path file() {
        return file;
    }

    private CustomItemDefinition parse(String id, ConfigurationSection section) {
        String materialRaw = section.getString("material");
        Material material = materialRaw == null ? null : Material.matchMaterial(materialRaw);
        if (MaterialChecks.isAirLike(material)) {
            logger.warning("[MelonCore/CustomContent] Skipping custom item '" + id + "': unknown material '" + materialRaw + "'.");
            return null;
        }
        String displayName = section.getString("display-name", id);
        List<String> lore = section.getStringList("lore");
        boolean glow = section.getBoolean("glow", false);
        boolean unbreakable = section.getBoolean("unbreakable", false);
        Integer customModelData = section.contains("custom-model-data")
                ? section.getInt("custom-model-data")
                : null;
        Map<String, Integer> enchantments = new LinkedHashMap<>();
        ConfigurationSection ench = section.getConfigurationSection("enchantments");
        if (ench != null) {
            for (String key : ench.getKeys(false)) {
                int level = ench.getInt(key, 0);
                if (level > 0) {
                    enchantments.put(key.toLowerCase(Locale.ROOT), Math.min(level, 255));
                }
            }
        }
        return new CustomItemDefinition(id, material, displayName, lore, glow, unbreakable, customModelData, enchantments);
    }

    private Enchantment resolveEnchantment(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        NamespacedKey key = rawKey.contains(":")
                ? NamespacedKey.fromString(rawKey.toLowerCase(Locale.ROOT))
                : new NamespacedKey("minecraft", rawKey.toLowerCase(Locale.ROOT));
        if (key == null) {
            return null;
        }
        Registry<Enchantment> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        return registry.get(key);
    }

    private Component parse(String miniMessageText) {
        return miniMessage.deserialize(miniMessageText == null ? "" : miniMessageText)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
