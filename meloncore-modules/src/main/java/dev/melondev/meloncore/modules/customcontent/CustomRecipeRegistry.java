package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.Keyed;

import java.nio.file.Path;
import java.util.ArrayList;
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
 * Loads custom shaped/shapeless recipes, registers them under {@code meloncore:recipe_<id>},
 * and cleanly unregisters every owned recipe on disable/reload. Also provides the optional
 * classic SMP recipe toggles defined in {@code modules/custom-content.yml}.
 */
public class CustomRecipeRegistry {

    public static final String KEY_NAMESPACE = "meloncore";
    public static final String KEY_PREFIX = "recipe_";

    private final YamlFileStore storage;
    private final Path file;
    private final CustomItemRegistry customItems;
    private final Logger logger;
    private final YamlConfiguration yaml = new YamlConfiguration();
    private final Map<String, CustomRecipeDefinition> customDefinitions = new LinkedHashMap<>();
    private final List<CustomRecipeDefinition> classicDefinitions = new ArrayList<>();
    private final Map<NamespacedKey, CustomRecipeDefinition> activeByKey = new LinkedHashMap<>();
    private final Set<NamespacedKey> registeredKeys = new java.util.LinkedHashSet<>();

    public CustomRecipeRegistry(YamlFileStore storage, Path file, CustomItemRegistry customItems, Logger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.file = Objects.requireNonNull(file, "file");
        this.customItems = Objects.requireNonNull(customItems, "customItems");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public static boolean isValidId(String id) {
        return id != null && id.matches("^[a-z0-9][a-z0-9_-]{0,47}$");
    }

    public static NamespacedKey keyFor(String id) {
        return new NamespacedKey(KEY_NAMESPACE, KEY_PREFIX + id.toLowerCase(Locale.ROOT));
    }

    /**
     * Reloads recipe definitions from disk plus the active config toggles and re-registers them.
     */
    public synchronized void reload(CustomContentSettings settings) {
        Map<String, CustomRecipeDefinition> loadedCustom = new LinkedHashMap<>();
        YamlConfiguration loaded = storage.loadSafe(file);
        try {
            yaml.loadFromString(loaded.saveToString());
        } catch (Exception ignored) {
            // Fall back to a clean YAML document when a malformed snapshot cannot be copied.
        }
        ConfigurationSection root = yaml.getConfigurationSection("recipes");
        if (root != null) {
            for (String rawId : root.getKeys(false)) {
                String id = rawId.toLowerCase(Locale.ROOT).trim();
                if (!isValidId(id)) {
                    logger.warning("[MelonCore/CustomContent] Skipping recipe with invalid id '" + rawId + "'.");
                    continue;
                }
                ConfigurationSection section = root.getConfigurationSection(rawId);
                if (section == null) {
                    continue;
                }
                try {
                    loadedCustom.put(id, parseRecipe(id, section, false));
                } catch (RuntimeException ex) {
                    logger.warning("[MelonCore/CustomContent] Skipping invalid recipe '" + id + "': " + ex.getMessage());
                }
            }
        }

        List<CustomRecipeDefinition> loadedClassic = classicDefinitions(settings);
        unregisterAll();
        customDefinitions.clear();
        customDefinitions.putAll(loadedCustom);
        classicDefinitions.clear();
        classicDefinitions.addAll(loadedClassic);
        registerAll();
    }

    public synchronized void unregisterAll() {
        if (Bukkit.getServer() != null) {
            for (NamespacedKey key : new ArrayList<>(registeredKeys)) {
                try {
                    Bukkit.removeRecipe(key);
                } catch (Throwable ex) {
                    logger.warning("[MelonCore/CustomContent] Failed removing recipe " + key + ": " + ex.getMessage());
                }
            }
        }
        registeredKeys.clear();
        activeByKey.clear();
    }

    private void registerAll() {
        if (Bukkit.getServer() == null) {
            return;
        }
        Map<String, CustomRecipeDefinition> ordered = new LinkedHashMap<>();
        for (CustomRecipeDefinition def : classicDefinitions) {
            ordered.put(def.id(), def);
        }
        for (CustomRecipeDefinition def : customDefinitions.values()) {
            ordered.put(def.id(), def);
        }
        for (CustomRecipeDefinition def : ordered.values()) {
            NamespacedKey key = keyFor(def.id());
            try {
                Recipe recipe = buildRecipe(def, key);
                if (recipe == null) {
                    continue;
                }
                if (Bukkit.addRecipe(recipe)) {
                    registeredKeys.add(key);
                    activeByKey.put(key, def);
                } else {
                    logger.warning("[MelonCore/CustomContent] Recipe '" + def.id() + "' was not accepted by the server.");
                }
            } catch (RuntimeException ex) {
                logger.warning("[MelonCore/CustomContent] Failed registering recipe '" + def.id() + "': " + ex.getMessage());
            }
        }
    }

    private Recipe buildRecipe(CustomRecipeDefinition def, NamespacedKey key) {
        ItemStack result;
        if (def.result().isCustom()) {
            Optional<ItemStack> custom = customItems.create(def.result().customItemId(), def.result().amount());
            if (custom.isEmpty()) {
                logger.warning("[MelonCore/CustomContent] Recipe '" + def.id() + "' references unknown custom item '"
                        + def.result().customItemId() + "'.");
                return null;
            }
            result = custom.get();
        } else {
            result = new ItemStack(def.result().material(), def.result().amount());
        }

        if (def.type() == CustomRecipeDefinition.RecipeType.SHAPED) {
            ShapedRecipe recipe = new ShapedRecipe(key, result);
            recipe.shape(def.shape().toArray(String[]::new));
            for (Map.Entry<Character, Material> entry : def.shapedIngredients().entrySet()) {
                recipe.setIngredient(entry.getKey(), new RecipeChoice.MaterialChoice(entry.getValue()));
            }
            return recipe;
        }

        ShapelessRecipe recipe = new ShapelessRecipe(key, result);
        for (CustomRecipeDefinition.Ingredient ingredient : def.shapelessIngredients()) {
            for (int i = 0; i < ingredient.amount(); i++) {
                recipe.addIngredient(new RecipeChoice.MaterialChoice(ingredient.material()));
            }
        }
        return recipe;
    }

    /**
     * Returns the one-craft identifier if the crafted recipe is a registered one-craft recipe.
     */
    public synchronized String oneCraftIdFor(Recipe recipe) {
        if (!(recipe instanceof Keyed keyed)) {
            return null;
        }
        NamespacedKey key;
        try {
            key = keyed.getKey();
        } catch (RuntimeException ex) {
            return null;
        }
        CustomRecipeDefinition def = activeByKey.get(key);
        if (def == null) {
            return null;
        }
        return def.oneCraftId();
    }

    public synchronized List<CustomRecipeDefinition> customDefinitions() {
        return List.copyOf(customDefinitions.values());
    }

    public synchronized List<CustomRecipeDefinition> classicDefinitions() {
        return List.copyOf(classicDefinitions);
    }

    public synchronized List<CustomRecipeDefinition> displayDefinitions() {
        Map<String, CustomRecipeDefinition> merged = new LinkedHashMap<>();
        for (CustomRecipeDefinition def : classicDefinitions) {
            merged.put(def.id(), def);
        }
        for (CustomRecipeDefinition def : customDefinitions.values()) {
            merged.put(def.id(), def);
        }
        return List.copyOf(merged.values());
    }

    public synchronized Set<NamespacedKey> registeredKeys() {
        return Collections.unmodifiableSet(Set.copyOf(registeredKeys));
    }

    public Path file() {
        return file;
    }

    private CustomRecipeDefinition parseRecipe(String id, ConfigurationSection section, boolean builtin) {
        String typeRaw = section.getString("type");
        CustomRecipeDefinition.RecipeType type;
        if (typeRaw == null || typeRaw.isBlank()) {
            type = section.contains("shape") ? CustomRecipeDefinition.RecipeType.SHAPED : CustomRecipeDefinition.RecipeType.SHAPELESS;
        } else {
            try {
                type = CustomRecipeDefinition.RecipeType.valueOf(typeRaw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Unknown recipe type '" + typeRaw + "'");
            }
        }

        CustomRecipeDefinition.Result result = parseResult(section.getConfigurationSection("result"));
        String oneCraftId = null;
        if (section.getBoolean("one-craft", false)) {
            oneCraftId = id;
        }
        String explicit = section.getString("one-craft-id");
        if (explicit != null && !explicit.isBlank()) {
            String normalized = explicit.trim().toLowerCase(Locale.ROOT);
            if (!OneCraftStore.isValidId(normalized)) {
                throw new IllegalArgumentException("Invalid one-craft-id '" + explicit + "'");
            }
            oneCraftId = normalized;
        }

        if (type == CustomRecipeDefinition.RecipeType.SHAPED) {
            List<String> shape = section.getStringList("shape");
            if (shape.isEmpty() || shape.size() > 3) {
                throw new IllegalArgumentException("Shaped recipe must define 1-3 shape rows");
            }
            int width = shape.get(0).length();
            if (width < 1 || width > 3) {
                throw new IllegalArgumentException("Shape rows must be 1-3 characters wide");
            }
            for (String row : shape) {
                if (row.length() != width) {
                    throw new IllegalArgumentException("All shape rows must have the same width");
                }
            }
            Map<Character, Material> ingredients = new LinkedHashMap<>();
            ConfigurationSection ingSection = section.getConfigurationSection("ingredients");
            if (ingSection == null) {
                throw new IllegalArgumentException("Shaped recipe needs an ingredients section");
            }
            for (String key : ingSection.getKeys(false)) {
                if (key.length() != 1) {
                    throw new IllegalArgumentException("Ingredient key must be a single character: " + key);
                }
                Material material = parseMaterial(ingSection.getString(key), "ingredient " + key);
                ingredients.put(key.charAt(0), material);
            }
            for (String row : shape) {
                for (char symbol : row.toCharArray()) {
                    if (symbol == ' ') {
                        continue;
                    }
                    if (!ingredients.containsKey(symbol)) {
                        throw new IllegalArgumentException("Shape symbol '" + symbol + "' has no ingredient");
                    }
                }
            }
            if (ingredients.isEmpty()) {
                throw new IllegalArgumentException("Shaped recipe has no ingredients");
            }
            return new CustomRecipeDefinition(id, type, result, shape, ingredients, List.of(), oneCraftId, builtin);
        }

        List<CustomRecipeDefinition.Ingredient> shapeless = new ArrayList<>();
        Object rawIngredients = section.get("ingredients");
        if (rawIngredients instanceof ConfigurationSection ingSection) {
            for (String materialKey : ingSection.getKeys(false)) {
                Material material = parseMaterial(materialKey, "ingredient " + materialKey);
                int amount = ingSection.getInt(materialKey, 0);
                shapeless.add(new CustomRecipeDefinition.Ingredient(material, amount));
            }
        } else if (rawIngredients instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof String s) {
                    shapeless.add(new CustomRecipeDefinition.Ingredient(parseMaterial(s, "ingredient"), 1));
                } else if (element instanceof ConfigurationSection sec) {
                    Material material = parseMaterial(sec.getString("material"), "ingredient");
                    shapeless.add(new CustomRecipeDefinition.Ingredient(material, sec.getInt("amount", 1)));
                }
            }
        }
        if (shapeless.isEmpty()) {
            throw new IllegalArgumentException("Shapeless recipe has no ingredients");
        }
        int totalItems = shapeless.stream().mapToInt(CustomRecipeDefinition.Ingredient::amount).sum();
        if (totalItems > 9) {
            throw new IllegalArgumentException("Shapeless recipe may contain at most 9 items");
        }
        return new CustomRecipeDefinition(id, type, result, List.of(), Map.of(), shapeless, oneCraftId, builtin);
    }

    private CustomRecipeDefinition.Result parseResult(ConfigurationSection result) {
        if (result == null) {
            throw new IllegalArgumentException("Missing result section");
        }
        int amount = result.getInt("amount", 1);
        String customId = result.getString("custom-item");
        if (customId != null && !customId.isBlank()) {
            return new CustomRecipeDefinition.Result(null, customId.trim().toLowerCase(Locale.ROOT), amount);
        }
        Material material = parseMaterial(result.getString("material"), "result material");
        return new CustomRecipeDefinition.Result(material, null, amount);
    }

    private static Material parseMaterial(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Missing " + label);
        }
        Material material = Material.matchMaterial(raw.trim());
        if (MaterialChecks.isAirLike(material)) {
            throw new IllegalArgumentException("Unknown " + label + ": " + raw);
        }
        return material;
    }

    public static List<CustomRecipeDefinition> classicDefinitions(CustomContentSettings settings) {
        List<CustomRecipeDefinition> list = new ArrayList<>();
        if (settings.classicEasyGoldenApple()) {
            Map<Character, Material> ing = new LinkedHashMap<>();
            ing.put('N', Material.GOLD_NUGGET);
            ing.put('A', Material.APPLE);
            list.add(new CustomRecipeDefinition(
                    "easy-golden-apple",
                    CustomRecipeDefinition.RecipeType.SHAPED,
                    new CustomRecipeDefinition.Result(Material.GOLDEN_APPLE, null, 1),
                    List.of("NNN", "NAN", "NNN"),
                    ing,
                    List.of(),
                    null,
                    true
            ));
        }
        if (settings.classicEnchantedGoldenApple()) {
            Map<Character, Material> ing = new LinkedHashMap<>();
            ing.put('G', Material.GOLD_BLOCK);
            ing.put('A', Material.APPLE);
            list.add(new CustomRecipeDefinition(
                    "enchanted-golden-apple",
                    CustomRecipeDefinition.RecipeType.SHAPED,
                    new CustomRecipeDefinition.Result(Material.ENCHANTED_GOLDEN_APPLE, null, 1),
                    List.of("GGG", "GAG", "GGG"),
                    ing,
                    List.of(),
                    null,
                    true
            ));
        }
        if (settings.classicCobweb()) {
            Map<Character, Material> ing = new LinkedHashMap<>();
            ing.put('S', Material.STRING);
            list.add(new CustomRecipeDefinition(
                    "cobweb",
                    CustomRecipeDefinition.RecipeType.SHAPED,
                    new CustomRecipeDefinition.Result(Material.COBWEB, null, 1),
                    List.of("SS", "SS"),
                    ing,
                    List.of(),
                    null,
                    true
            ));
        }
        return list;
    }
}
