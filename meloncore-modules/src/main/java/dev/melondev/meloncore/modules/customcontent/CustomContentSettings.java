package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Objects;

/**
 * Immutable snapshot of {@code modules/custom-content.yml}. All numeric values are validated
 * at reload time before the snapshot is applied to the running module.
 */
public record CustomContentSettings(
        int maxCustomItemAmount,
        boolean classicEasyGoldenApple,
        boolean classicEnchantedGoldenApple,
        boolean classicCobweb,
        boolean oneCraftBroadcast,
        String oneCraftTitle,
        String oneCraftSubtitle,
        String oneCraftSound,
        boolean requireSpecificRitualPermission,
        int defaultRitualDurationSeconds,
        int ritualParticleIntervalTicks,
        boolean ritualBroadcast,
        double goldenHeadDropChance,
        int goldenHeadCooldownSeconds,
        int goldenHeadRegenDurationSeconds,
        int goldenHeadRegenAmplifier,
        int goldenHeadAbsorptionDurationSeconds,
        int goldenHeadAbsorptionAmplifier,
        int goldenHeadSpeedDurationSeconds,
        int goldenHeadSpeedAmplifier
) {

    public static final int MIN_CUSTOM_ITEM_AMOUNT = 1;
    public static final int MAX_CUSTOM_ITEM_AMOUNT = 64;
    public static final int MIN_RITUAL_DURATION_SECONDS = 1;
    public static final int MAX_RITUAL_DURATION_SECONDS = 3600;
    public static final int MIN_PARTICLE_INTERVAL_TICKS = 1;
    public static final int MAX_PARTICLE_INTERVAL_TICKS = 100;
    public static final int MAX_GOLDEN_HEAD_COOLDOWN_SECONDS = 86400;
    public static final int MAX_EFFECT_DURATION_SECONDS = 3600;
    public static final int MAX_EFFECT_AMPLIFIER = 10;

    public static final String DEFAULT_TITLE = "<gradient:#FDE047:#F59E0B><bold>ONE-CRAFT CLAIMED</bold></gradient>";
    public static final String DEFAULT_SUBTITLE = "<#E5E7EB><item> <#9CA3AF>has been permanently claimed!";
    public static final String DEFAULT_SOUND = "ui.toast.challenge_complete";

    public static CustomContentSettings defaults() {
        return fromConfig(new YamlConfiguration());
    }

    public static CustomContentSettings fromConfig(YamlConfiguration cfg) {
        Objects.requireNonNull(cfg, "cfg");
        return new CustomContentSettings(
                cfg.getInt("custom-items.max-amount", MAX_CUSTOM_ITEM_AMOUNT),
                classicEnabled(cfg, "easy-golden-apple"),
                classicEnabled(cfg, "enchanted-golden-apple"),
                classicEnabled(cfg, "cobweb"),
                cfg.getBoolean("one-craft.broadcast", true),
                cfg.getString("one-craft.title", DEFAULT_TITLE),
                cfg.getString("one-craft.subtitle", DEFAULT_SUBTITLE),
                cfg.getString("one-craft.sound", DEFAULT_SOUND),
                cfg.getBoolean("altars.require-specific-permission", false),
                cfg.getInt("altars.default-duration-seconds", 10),
                cfg.getInt("altars.particle-interval-ticks", 5),
                cfg.getBoolean("altars.broadcast", true),
                cfg.getDouble("golden-heads.drop-chance", 0.25),
                cfg.getInt("golden-heads.cooldown-seconds", 300),
                cfg.getInt("golden-heads.effects.regeneration.duration-seconds", 8),
                cfg.getInt("golden-heads.effects.regeneration.amplifier", 1),
                cfg.getInt("golden-heads.effects.absorption.duration-seconds", 120),
                cfg.getInt("golden-heads.effects.absorption.amplifier", 0),
                cfg.getInt("golden-heads.effects.speed.duration-seconds", 120),
                cfg.getInt("golden-heads.effects.speed.amplifier", 0)
        );
    }

    private static boolean classicEnabled(YamlConfiguration cfg, String id) {
        String base = "recipes.classic." + id;
        Object raw = cfg.get(base);
        if (raw instanceof Boolean value) {
            return value;
        }
        return cfg.getBoolean(base + ".enabled", false);
    }

    /**
     * Strict validation of a candidate YAML document prior to hot-reload activation.
     */
    public static ValidationResult validate(YamlConfiguration candidate) {
        ValidationResult result = ValidationResult.ok();
        if (candidate == null) {
            return result.error("Configuration candidate is null.");
        }
        if (candidate.contains("enabled") && !(candidate.get("enabled") instanceof Boolean)) {
            result.error("Key 'enabled' must be a boolean (true/false).");
        }
        validateSectionIfPresent(candidate, "custom-items", result);
        validateSectionIfPresent(candidate, "recipes", result);
        validateSectionIfPresent(candidate, "recipes.classic", result);
        validateSectionIfPresent(candidate, "one-craft", result);
        validateSectionIfPresent(candidate, "altars", result);
        validateSectionIfPresent(candidate, "golden-heads", result);
        validateSectionIfPresent(candidate, "golden-heads.effects", result);

        validateIntRange(candidate, "custom-items.max-amount", MIN_CUSTOM_ITEM_AMOUNT, MAX_CUSTOM_ITEM_AMOUNT, result);

        validateSectionObject(candidate, "recipes.classic.easy-golden-apple", result);
        validateSectionObject(candidate, "recipes.classic.enchanted-golden-apple", result);
        validateSectionObject(candidate, "recipes.classic.cobweb", result);
        validateBoolean(candidate, "recipes.classic.easy-golden-apple.enabled", result);
        validateBoolean(candidate, "recipes.classic.enchanted-golden-apple.enabled", result);
        validateBoolean(candidate, "recipes.classic.cobweb.enabled", result);

        validateBoolean(candidate, "one-craft.broadcast", result);
        validateString(candidate, "one-craft.title", false, result);
        validateString(candidate, "one-craft.subtitle", false, result);
        validateString(candidate, "one-craft.sound", false, result);

        validateBoolean(candidate, "altars.require-specific-permission", result);
        validateIntRange(candidate, "altars.default-duration-seconds", MIN_RITUAL_DURATION_SECONDS, MAX_RITUAL_DURATION_SECONDS, result);
        validateIntRange(candidate, "altars.particle-interval-ticks", MIN_PARTICLE_INTERVAL_TICKS, MAX_PARTICLE_INTERVAL_TICKS, result);
        validateBoolean(candidate, "altars.broadcast", result);

        validateDoubleRange(candidate, "golden-heads.drop-chance", 0.0D, 1.0D, result);
        validateIntRange(candidate, "golden-heads.cooldown-seconds", 0, MAX_GOLDEN_HEAD_COOLDOWN_SECONDS, result);
        validateEffect(candidate, "regeneration", result);
        validateEffect(candidate, "absorption", result);
        validateEffect(candidate, "speed", result);
        return result;
    }

    private static void validateEffect(YamlConfiguration candidate, String effect, ValidationResult result) {
        validateSectionObject(candidate, "golden-heads.effects." + effect, result);
        validateIntRange(candidate, "golden-heads.effects." + effect + ".duration-seconds", 0, MAX_EFFECT_DURATION_SECONDS, result);
        validateIntRange(candidate, "golden-heads.effects." + effect + ".amplifier", 0, MAX_EFFECT_AMPLIFIER, result);
    }

    private static void validateSectionIfPresent(YamlConfiguration cfg, String path, ValidationResult result) {
        if (!cfg.contains(path)) {
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof ConfigurationSection)) {
            result.error("'" + path + "' must be a YAML section.");
        }
    }

    private static void validateSectionObject(YamlConfiguration cfg, String path, ValidationResult result) {
        if (!cfg.contains(path)) {
            return;
        }
        Object raw = cfg.get(path);
        // Leaf names under these sections may be configured as a plain boolean for convenience.
        if (raw instanceof ConfigurationSection) {
            return;
        }
        if (path.startsWith("recipes.classic.") && raw instanceof Boolean) {
            return;
        }
        result.error("'" + path + "' must be a YAML section.");
    }

    private static void validateBoolean(YamlConfiguration cfg, String path, ValidationResult result) {
        if (!cfg.contains(path)) {
            return;
        }
        if (!(cfg.get(path) instanceof Boolean)) {
            result.error("'" + path + "' must be a boolean (true/false).");
        }
    }

    private static void validateString(YamlConfiguration cfg, String path, boolean allowBlank, ValidationResult result) {
        if (!cfg.contains(path)) {
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof String s)) {
            result.error("'" + path + "' must be a string.");
        } else if (!allowBlank && s.isBlank()) {
            result.error("'" + path + "' must not be blank.");
        }
    }

    private static void validateIntRange(YamlConfiguration cfg, String path, int min, int max, ValidationResult result) {
        if (!cfg.contains(path)) {
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof Number number)) {
            result.error("'" + path + "' must be an integer between " + min + " and " + max + ".");
            return;
        }
        double value = number.doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value) || value != Math.rint(value)) {
            result.error("'" + path + "' must be an integer between " + min + " and " + max + ".");
            return;
        }
        long intValue = number.longValue();
        if (intValue < min || intValue > max) {
            result.error("'" + path + "' must be between " + min + " and " + max + " (found " + intValue + ").");
        }
    }

    private static void validateDoubleRange(YamlConfiguration cfg, String path, double min, double max, ValidationResult result) {
        if (!cfg.contains(path)) {
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof Number number)) {
            result.error("'" + path + "' must be a number between " + min + " and " + max + ".");
            return;
        }
        double value = number.doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value) || value < min || value > max) {
            result.error("'" + path + "' must be between " + min + " and " + max + " (found " + value + ").");
        }
    }
}
