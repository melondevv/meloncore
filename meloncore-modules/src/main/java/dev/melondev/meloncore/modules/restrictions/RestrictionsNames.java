package dev.melondev.meloncore.modules.restrictions;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.Locale;
import java.util.Set;

/**
 * Name resolution helpers for restriction policies. All lookups fall back to vanilla
 * key sets when the Paper registry is unavailable (for example during headless unit tests).
 */
final class RestrictionsNames {

    private static final Set<String> VANILLA_ENCHANTMENTS = Set.of(
            "protection", "fire_protection", "feather_falling", "blast_protection",
            "projectile_protection", "respiration", "aqua_affinity", "thorns",
            "depth_strider", "frost_walker", "binding_curse", "soul_speed", "swift_sneak",
            "sharpness", "smite", "bane_of_arthropods", "knockback", "fire_aspect",
            "looting", "sweeping_edge", "efficiency", "silk_touch", "unbreaking",
            "fortune", "power", "punch", "flame", "infinity", "luck_of_the_sea",
            "lure", "loyalty", "impaling", "riptide", "channeling", "multishot",
            "quick_charge", "piercing", "density", "breach", "wind_burst", "mending",
            "vanishing_curse"
    );

    private static final Set<String> VANILLA_EFFECTS = Set.of(
            "speed", "slowness", "haste", "mining_fatigue", "strength", "instant_health",
            "instant_damage", "jump_boost", "nausea", "regeneration", "resistance",
            "fire_resistance", "water_breathing", "invisibility", "blindness",
            "night_vision", "hunger", "weakness", "poison", "wither", "health_boost",
            "absorption", "saturation", "glowing", "levitation", "luck", "unluck",
            "slow_falling", "conduit_power", "dolphins_grace", "bad_omen",
            "hero_of_the_village", "darkness", "trial_omen", "raid_omen",
            "wind_charged", "weaving", "oozing", "infested"
    );

    private RestrictionsNames() {
    }

    static String normalizeKey(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (value.isEmpty()) {
            return "";
        }
        if (!value.contains(":")) {
            value = "minecraft:" + value;
        }
        return value;
    }

    static boolean isValidKeySyntax(String normalized) {
        return !normalized.isEmpty() && NamespacedKey.fromString(normalized) != null;
    }

    static boolean isValidEnchantment(String normalized) {
        if (!isValidKeySyntax(normalized)) {
            return false;
        }
        NamespacedKey key = NamespacedKey.fromString(normalized);
        try {
            org.bukkit.Registry<Enchantment> registry = RegistryAccess.registryAccess()
                    .getRegistry(RegistryKey.ENCHANTMENT);
            Enchantment enchantment = registry.get(key);
            return enchantment != null;
        } catch (Throwable registryUnavailable) {
            return VANILLA_ENCHANTMENTS.contains(key.getKey());
        }
    }

    static boolean isValidEffectKey(String normalized) {
        if (!isValidKeySyntax(normalized)) {
            return false;
        }
        NamespacedKey key = NamespacedKey.fromString(normalized);
        try {
            org.bukkit.Registry<PotionEffectType> registry = RegistryAccess.registryAccess()
                    .getRegistry(RegistryKey.MOB_EFFECT);
            PotionEffectType effect = registry.get(key);
            return effect != null;
        } catch (Throwable registryUnavailable) {
            return VANILLA_EFFECTS.contains(key.getKey());
        }
    }

    static PotionType parsePotionType(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(colon + 1);
        }
        value = value.replace(' ', '_').replace('-', '_').toUpperCase(Locale.ROOT);
        if (value.isEmpty()) {
            return null;
        }
        try {
            return PotionType.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    static String keyOf(Enchantment enchantment) {
        if (enchantment == null) {
            return "";
        }
        NamespacedKey key = enchantment.getKey();
        return key == null ? "" : key.toString().toLowerCase(Locale.ROOT);
    }

    static String keyOf(PotionEffectType effectType) {
        if (effectType == null) {
            return "";
        }
        NamespacedKey key = effectType.getKey();
        return key == null ? "" : key.toString().toLowerCase(Locale.ROOT);
    }

    static Material matchMaterial(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        Material material = Material.matchMaterial(trimmed);
        if (material == null) {
            material = Material.matchMaterial(trimmed.toUpperCase(Locale.ROOT));
        }
        if (material == null) {
            material = Material.matchMaterial(trimmed.toLowerCase(Locale.ROOT));
        }
        return material;
    }

    static String enumName(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(colon + 1);
        }
        return value.replace('.', '_').replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT);
    }

    static Set<String> knownEnchantmentNames() {
        return VANILLA_ENCHANTMENTS;
    }
}
