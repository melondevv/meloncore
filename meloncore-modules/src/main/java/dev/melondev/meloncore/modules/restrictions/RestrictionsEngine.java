package dev.melondev.meloncore.modules.restrictions;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Pure policy engine for item bans/limits, enchantment bans/caps and potion restrictions.
 * All methods are safe to call from any region thread and perform no scheduling.
 */
public final class RestrictionsEngine {

    private final RestrictionsConfig config;

    public RestrictionsEngine(RestrictionsConfig config) {
        this.config = config;
    }

    public RestrictionsConfig config() {
        return config;
    }

    // ------------------------------------------------------------------
    // Item bans and limits
    // ------------------------------------------------------------------

    public boolean isItemBanned(Material material) {
        return material != null
                && config.itemPolicy().enabled()
                && config.itemPolicy().bannedItems().contains(material);
    }

    public OptionalInt itemLimit(Material material) {
        if (material == null || !config.itemPolicy().enabled()) {
            return OptionalInt.empty();
        }
        Integer limit = config.itemPolicy().limits().get(material);
        return limit == null || limit <= 0 ? OptionalInt.empty() : OptionalInt.of(limit);
    }

    public Set<Material> limitedMaterials() {
        if (!config.itemPolicy().enabled()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(config.itemPolicy().limits().keySet());
    }

    public int countMaterial(Material material, Iterable<ItemStack> storage, Iterable<ItemStack> armor, ItemStack offhand) {
        if (material == null) {
            return 0;
        }
        int total = 0;
        total += countIn(material, storage);
        total += countIn(material, armor);
        if (offhand != null && offhand.getType() == material) {
            total += Math.max(0, offhand.getAmount());
        }
        return total;
    }

    private static int countIn(Material material, Iterable<ItemStack> stacks) {
        if (stacks == null) {
            return 0;
        }
        int total = 0;
        for (ItemStack stack : stacks) {
            if (stack != null && stack.getType() == material) {
                total += Math.max(0, stack.getAmount());
            }
        }
        return total;
    }

    public int excessForTotal(Material material, int totalAmount) {
        OptionalInt limit = itemLimit(material);
        if (limit.isEmpty()) {
            return 0;
        }
        return Math.max(0, totalAmount - limit.getAsInt());
    }

    public int maxAllowedAmount(Material material, int materialMaxStack) {
        OptionalInt limit = itemLimit(material);
        if (limit.isEmpty()) {
            return materialMaxStack;
        }
        return Math.min(materialMaxStack, limit.getAsInt());
    }

    // ------------------------------------------------------------------
    // Enchantments
    // ------------------------------------------------------------------

    public boolean isEnchantmentBanned(Enchantment enchantment) {
        return enchantment != null && isEnchantmentKeyBanned(RestrictionsNames.keyOf(enchantment));
    }

    public boolean isEnchantmentKeyBanned(String normalizedKey) {
        if (normalizedKey == null || normalizedKey.isEmpty() || !config.enchantPolicy().enabled()) {
            return false;
        }
        return config.enchantPolicy().bannedKeys().contains(normalizedKey);
    }

    public OptionalInt enchantmentLimit(Enchantment enchantment) {
        return enchantment == null ? OptionalInt.empty() : enchantmentKeyLimit(RestrictionsNames.keyOf(enchantment));
    }

    public OptionalInt enchantmentKeyLimit(String normalizedKey) {
        if (normalizedKey == null || normalizedKey.isEmpty() || !config.enchantPolicy().enabled()) {
            return OptionalInt.empty();
        }
        Integer cap = config.enchantPolicy().maxLevels().get(normalizedKey);
        return cap == null || cap <= 0 ? OptionalInt.empty() : OptionalInt.of(cap);
    }

    public int clampEnchantmentLevel(Enchantment enchantment, int level) {
        return enchantment == null ? level : clampEnchantmentKeyLevel(RestrictionsNames.keyOf(enchantment), level);
    }

    public int clampEnchantmentKeyLevel(String normalizedKey, int level) {
        if (isEnchantmentKeyBanned(normalizedKey)) {
            return 0;
        }
        OptionalInt cap = enchantmentKeyLimit(normalizedKey);
        if (cap.isEmpty()) {
            return level;
        }
        return Math.min(level, cap.getAsInt());
    }

    public Map<String, Integer> sanitizeEnchantmentKeys(Map<String, Integer> current) {
        if (current == null || current.isEmpty() || !config.enchantPolicy().enabled()) {
            return current == null ? Map.of() : new LinkedHashMap<>(current);
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : current.entrySet()) {
            String key = entry.getKey();
            Integer level = entry.getValue();
            if (key == null || level == null || level <= 0) {
                continue;
            }
            int allowed = clampEnchantmentKeyLevel(key, level);
            if (allowed > 0) {
                result.put(key, allowed);
            }
        }
        return result;
    }

    /**
     * Sanitizes an item stack in place, removing banned enchantments and clamping capped levels.
     *
     * @return true when the stack was modified.
     */
    public boolean sanitizeItem(ItemStack stack) {
        if (stack == null || !config.enchantPolicy().enabled()) {
            return false;
        }
        Map<Enchantment, Integer> current = stack.getEnchantments();
        if (current == null || current.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> entry : new ArrayList<>(current.entrySet())) {
            Enchantment enchantment = entry.getKey();
            Integer level = entry.getValue();
            if (enchantment == null || level == null) {
                continue;
            }
            String key = RestrictionsNames.keyOf(enchantment);
            if (isEnchantmentKeyBanned(key)) {
                stack.removeEnchantment(enchantment);
                changed = true;
                continue;
            }
            int allowed = clampEnchantmentKeyLevel(key, level);
            if (allowed > 0 && allowed < level) {
                stack.removeEnchantment(enchantment);
                stack.addUnsafeEnchantment(enchantment, allowed);
                changed = true;
            }
        }
        return changed;
    }

    // ------------------------------------------------------------------
    // Potions
    // ------------------------------------------------------------------

    public boolean isPotionMaterial(Material material) {
        if (material == null) {
            return false;
        }
        if (material == Material.POTION || material == Material.SPLASH_POTION || material == Material.LINGERING_POTION) {
            return true;
        }
        return material == Material.TIPPED_ARROW && config.potionPolicy().applyToTippedArrows();
    }

    public boolean isPotionTypeBanned(PotionType type) {
        if (type == null || !config.potionPolicy().enabled()) {
            return false;
        }
        if (config.potionPolicy().bannedTypes().contains(type)) {
            return true;
        }
        return config.potionPolicy().banTierTwo() && isTierTwo(type);
    }

    public boolean isTierTwo(PotionType type) {
        return type != null && type.name().startsWith("STRONG_");
    }

    public boolean isEffectBanned(PotionEffectType type) {
        return type != null && isEffectKeyBanned(RestrictionsNames.keyOf(type));
    }

    public boolean isEffectKeyBanned(String normalizedKey) {
        if (normalizedKey == null || normalizedKey.isEmpty() || !config.potionPolicy().enabled()) {
            return false;
        }
        return config.potionPolicy().bannedEffectKeys().contains(normalizedKey);
    }

    public boolean isPotionBanned(PotionType baseType, List<PotionEffect> customEffects, Material material) {
        if (!config.potionPolicy().enabled() || !isPotionMaterial(material)) {
            return false;
        }
        if (baseType != null) {
            if (isPotionTypeBanned(baseType)) {
                return true;
            }
            for (String baseEffectKey : baseTypeEffectKeys(baseType)) {
                if (config.potionPolicy().bannedEffectKeys().contains(baseEffectKey)) {
                    return true;
                }
            }
        }
        if (customEffects != null) {
            for (PotionEffect effect : customEffects) {
                if (effect == null || effect.getType() == null) {
                    continue;
                }
                if (isEffectBanned(effect.getType())) {
                    return true;
                }
                if (config.potionPolicy().banTierTwo() && effect.getAmplifier() >= 1) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean isPotionBanned(ItemStack stack) {
        if (stack == null || !config.potionPolicy().enabled()) {
            return false;
        }
        Material type = stack.getType();
        if (!isPotionMaterial(type)) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (!(meta instanceof PotionMeta potionMeta)) {
            return false;
        }
        return isPotionBanned(potionMeta.getBasePotionType(), potionMeta.getCustomEffects(), type);
    }

    private static List<String> baseTypeEffectKeys(PotionType type) {
        try {
            List<PotionEffect> effects = type.getPotionEffects();
            if (effects == null || effects.isEmpty()) {
                return List.of();
            }
            List<String> keys = new ArrayList<>(effects.size());
            for (PotionEffect effect : effects) {
                if (effect != null && effect.getType() != null) {
                    String key = RestrictionsNames.keyOf(effect.getType());
                    if (!key.isEmpty()) {
                        keys.add(key);
                    }
                }
            }
            return keys;
        } catch (Throwable unavailable) {
            return List.of();
        }
    }

    public OptionalInt durationOverrideTicks(PotionEffectType effectType) {
        if (effectType == null) {
            return OptionalInt.empty();
        }
        String key = RestrictionsNames.keyOf(effectType);
        Integer seconds = config.potionPolicy().durationOverridesSeconds().get(key);
        return seconds == null ? OptionalInt.empty() : OptionalInt.of(seconds * 20);
    }
}
