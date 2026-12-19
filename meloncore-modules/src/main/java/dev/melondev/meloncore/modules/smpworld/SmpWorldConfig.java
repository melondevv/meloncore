package dev.melondev.meloncore.modules.smpworld;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, validated snapshot of {@code modules/smp-world.yml}.
 * <p>
 * Validation is fail-closed: malformed types, missing keys, unknown enum values,
 * and out-of-range numbers are reported as errors before a reload can be applied.
 * Runtime parsing additionally clamps every numeric setting into safe bounds so a
 * hand-edited or legacy file can never crash the module.
 */
public record SmpWorldConfig(
        boolean enabled,
        Grace grace,
        Border border,
        Dimensions dimensions,
        Explosions explosions,
        Sleep sleep,
        Villagers villagers,
        Spawns spawns
) {

    public static final String MODULE_ID = "smp-world";
    public static final List<String> EXPLOSION_TYPES = List.of(
            "end-crystal", "respawn-anchor", "bed", "tnt-minecart", "tnt", "creeper"
    );

    public static final int MAX_GRACE_MINUTES = 10_080;          // 7 days
    public static final int MAX_GRACE_HARD_LIMIT = 525_600;      // 365 days
    public static final int MAX_BORDER_EXPAND_SECONDS = 604_800;// 7 days
    public static final double MAX_BORDER_SIZE = 59_999_968.0;   // Vanilla world border ceiling
    public static final double MIN_BORDER_SIZE = 1.0;

    public enum GraceProtection {
        PVP_ONLY("pvp-only"),
        ALL("all");

        private final String configValue;

        GraceProtection(String configValue) {
            this.configValue = configValue;
        }

        public String configValue() {
            return configValue;
        }

        static GraceProtection parse(String raw, GraceProtection fallback) {
            if (raw == null) {
                return fallback;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (GraceProtection value : values()) {
                if (value.configValue.equals(normalized)) {
                    return value;
                }
            }
            return fallback;
        }
    }

    public enum SleepMode {
        SINGLE("single"),
        PERCENTAGE("percentage");

        private final String configValue;

        SleepMode(String configValue) {
            this.configValue = configValue;
        }

        public String configValue() {
            return configValue;
        }

        static SleepMode parse(String raw, SleepMode fallback) {
            if (raw == null) {
                return fallback;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (SleepMode value : values()) {
                if (value.configValue.equals(normalized)) {
                    return value;
                }
            }
            return fallback;
        }
    }

    public enum VillagerProtection {
        OFF("off"),
        EXCEPT_ZOMBIES("except-zombies"),
        ALL("all");

        private final String configValue;

        VillagerProtection(String configValue) {
            this.configValue = configValue;
        }

        public String configValue() {
            return configValue;
        }

        static VillagerProtection parse(String raw, VillagerProtection fallback) {
            if (raw == null) {
                return fallback;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (VillagerProtection value : values()) {
                if (value.configValue.equals(normalized)) {
                    return value;
                }
            }
            return fallback;
        }
    }

    public record Grace(
            int defaultMinutes,
            int minMinutes,
            int maxMinutes,
            GraceProtection protectionMode,
            List<Integer> announceAtSeconds
    ) {
        public Grace {
            Objects.requireNonNull(protectionMode, "protectionMode");
            announceAtSeconds = announceAtSeconds == null ? List.of() : List.copyOf(announceAtSeconds);
        }
    }

    public record Border(
            String worldName,
            double defaultFrom,
            double defaultTo,
            int defaultExpandSeconds,
            double minSize,
            double maxSize,
            double step,
            double resetSize
    ) {
        public Border {
            worldName = worldName == null || worldName.isBlank() ? "world" : worldName;
        }
    }

    public record Dimensions(boolean netherEnabled, boolean endEnabled, boolean allowOpBypass) {}

    public record Explosions(
            boolean terrainGrief,
            Map<String, Boolean> defaults,
            Map<String, Map<String, Boolean>> worlds
    ) {
        public Explosions {
            defaults = defaults == null ? Map.of() : Map.copyOf(defaults);
            Map<String, Map<String, Boolean>> copied = new LinkedHashMap<>();
            if (worlds != null) {
                for (Map.Entry<String, Map<String, Boolean>> entry : worlds.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) {
                        continue;
                    }
                    copied.put(entry.getKey().toLowerCase(Locale.ROOT), Map.copyOf(entry.getValue()));
                }
            }
            worlds = Collections.unmodifiableMap(copied);
        }

        public boolean isExplosionAllowed(String worldName, String rawType) {
            String type = normalizeType(rawType);
            if (type == null || !EXPLOSION_TYPES.contains(type)) {
                return true;
            }
            if (worldName != null) {
                Map<String, Boolean> override = worlds.get(worldName.toLowerCase(Locale.ROOT));
                if (override != null && override.containsKey(type)) {
                    return Boolean.TRUE.equals(override.get(type));
                }
            }
            return defaults.getOrDefault(type, true);
        }

        public static String normalizeType(String rawType) {
            if (rawType == null) {
                return null;
            }
            String normalized = rawType.trim().toLowerCase(Locale.ROOT).replace('_', '-');
            return normalized.isEmpty() ? null : normalized;
        }
    }

    public record Sleep(boolean enabled, SleepMode mode, int percentage) {
        public Sleep {
            Objects.requireNonNull(mode, "mode");
        }
    }

    public record Villagers(VillagerProtection protectionMode, boolean instantRestock) {
        public Villagers {
            Objects.requireNonNull(protectionMode, "protectionMode");
        }
    }

    public record Spawns(boolean blockNaturalHostiles, boolean blockNaturalAnimals) {}

    public static SmpWorldConfig defaults() {
        return from(new YamlConfiguration());
    }

    /**
     * Parses a configuration into an immutable snapshot, clamping every numeric field
     * into safe bounds so runtime code never observes impossible values.
     */
    public static SmpWorldConfig from(YamlConfiguration cfg) {
        if (cfg == null) {
            cfg = new YamlConfiguration();
        }

        boolean enabled = cfg.getBoolean("enabled", true);

        int minMinutes = clampInt(cfg.getInt("grace.min-minutes", 1), 1, MAX_GRACE_MINUTES);
        int maxMinutes = clampInt(cfg.getInt("grace.max-minutes", MAX_GRACE_MINUTES), minMinutes, MAX_GRACE_HARD_LIMIT);
        int defaultMinutes = clampInt(cfg.getInt("grace.default-minutes", 60), minMinutes, maxMinutes);
        GraceProtection protection = GraceProtection.parse(
                cfg.getString("grace.protection-mode", "pvp-only"), GraceProtection.PVP_ONLY);
        List<Integer> announce = new ArrayList<>();
        if (cfg.isList("grace.announce-at-seconds")) {
            for (Object raw : cfg.getList("grace.announce-at-seconds", List.of())) {
                if (raw instanceof Number number) {
                    long value = number.longValue();
                    if (value > 0) {
                        announce.add((int) Math.min(value, Integer.MAX_VALUE));
                    }
                }
            }
        }
        announce = announce.stream().distinct().sorted(Collections.reverseOrder()).toList();
        if (announce.isEmpty()) {
            announce = List.of(300, 60, 30, 10, 5, 4, 3, 2, 1);
        }
        Grace grace = new Grace(defaultMinutes, minMinutes, maxMinutes, protection, announce);

        String worldName = cfg.getString("border.world-name", "world");
        if (worldName == null || worldName.isBlank()) {
            worldName = "world";
        }
        double minSize = clampDouble(cfg.getDouble("border.min-size", MIN_BORDER_SIZE), MIN_BORDER_SIZE, MAX_BORDER_SIZE);
        double maxSize = clampDouble(cfg.getDouble("border.max-size", MAX_BORDER_SIZE), minSize, MAX_BORDER_SIZE);
        double defaultFrom = clampDouble(cfg.getDouble("border.default-from", 200.0), minSize, maxSize);
        double defaultTo = clampDouble(cfg.getDouble("border.default-to", 2000.0), minSize, maxSize);
        int expandSeconds = clampInt(cfg.getInt("border.default-expand-seconds", 300), 0, MAX_BORDER_EXPAND_SECONDS);
        double step = clampDouble(cfg.getDouble("border.step", 250.0), 0.1, MAX_BORDER_SIZE);
        double resetSize = clampDouble(cfg.getDouble("border.reset-size", 2000.0), minSize, maxSize);
        Border border = new Border(worldName, defaultFrom, defaultTo, expandSeconds, minSize, maxSize, step, resetSize);

        Dimensions dimensions = new Dimensions(
                cfg.getBoolean("dimensions.nether-enabled", true),
                cfg.getBoolean("dimensions.end-enabled", true),
                cfg.getBoolean("dimensions.allow-op-bypass", false)
        );

        Map<String, Boolean> explosionDefaults = new LinkedHashMap<>();
        for (String type : EXPLOSION_TYPES) {
            explosionDefaults.put(type, cfg.getBoolean("explosions.defaults." + type, true));
        }
        Map<String, Map<String, Boolean>> explosionWorlds = new LinkedHashMap<>();
        ConfigurationSection worldsSection = cfg.getConfigurationSection("explosions.worlds");
        if (worldsSection != null) {
            for (String configuredWorld : worldsSection.getKeys(false)) {
                if (configuredWorld == null || configuredWorld.isBlank()) {
                    continue;
                }
                ConfigurationSection worldSection = worldsSection.getConfigurationSection(configuredWorld);
                if (worldSection == null) {
                    continue;
                }
                Map<String, Boolean> overrides = new LinkedHashMap<>();
                for (String rawKey : worldSection.getKeys(false)) {
                    String normalizedType = Explosions.normalizeType(rawKey);
                    if (normalizedType == null || !EXPLOSION_TYPES.contains(normalizedType)) {
                        continue;
                    }
                    overrides.put(normalizedType, worldSection.getBoolean(rawKey,
                            explosionDefaults.getOrDefault(normalizedType, true)));
                }
                explosionWorlds.put(configuredWorld.toLowerCase(Locale.ROOT), overrides);
            }
        }
        Explosions explosions = new Explosions(
                cfg.getBoolean("explosions.terrain-grief", true),
                explosionDefaults,
                explosionWorlds
        );

        SleepMode sleepMode = SleepMode.parse(cfg.getString("sleep.mode", "single"), SleepMode.SINGLE);
        int percentage = clampInt(cfg.getInt("sleep.percentage", 50), 1, 100);
        Sleep sleep = new Sleep(cfg.getBoolean("sleep.enabled", true), sleepMode, percentage);

        VillagerProtection villagerProtection = VillagerProtection.parse(
                cfg.getString("villagers.protection-mode", "off"), VillagerProtection.OFF);
        Villagers villagers = new Villagers(villagerProtection, cfg.getBoolean("villagers.instant-restock", false));

        Spawns spawns = new Spawns(
                cfg.getBoolean("spawns.block-natural-hostiles", false),
                cfg.getBoolean("spawns.block-natural-animals", false)
        );

        return new SmpWorldConfig(enabled, grace, border, dimensions, explosions, sleep, villagers, spawns);
    }

    /**
     * Strict schema and range validation performed before any reload swaps live state.
     */
    public static ValidationResult validate(YamlConfiguration cfg) {
        ValidationResult result = ValidationResult.ok();
        if (cfg == null) {
            result.error("Configuration is null.");
            return result;
        }

        requireBoolean(cfg, "enabled", result);

        // Grace period
        if (!cfg.isConfigurationSection("grace")) {
            result.error("[grace] Section is required.");
        } else {
            Integer min = requireInt(cfg, "grace.min-minutes", 1, MAX_GRACE_MINUTES, result);
            Integer max = requireInt(cfg, "grace.max-minutes", 1, MAX_GRACE_HARD_LIMIT, result);
            Integer def = requireInt(cfg, "grace.default-minutes", 1, MAX_GRACE_HARD_LIMIT, result);
            if (min != null && max != null && max < min) {
                result.error("grace.max-minutes must be >= grace.min-minutes (" + min + ").");
            }
            if (def != null && min != null && max != null && max >= min && (def < min || def > max)) {
                result.error("[grace] default-minutes must be between min-minutes and max-minutes.");
            }
            requireStringEnum(cfg, "grace.protection-mode",
                    Set.of("pvp-only", "all"), result);
            requireIntList(cfg, "grace.announce-at-seconds", 1, Integer.MAX_VALUE, result);
        }

        // Border
        if (!cfg.isConfigurationSection("border")) {
            result.error("[border] Section is required.");
        } else {
            requireNonBlankString(cfg, "border.world-name", result);
            Double min = requireDouble(cfg, "border.min-size", MIN_BORDER_SIZE, MAX_BORDER_SIZE, result);
            Double max = requireDouble(cfg, "border.max-size", MIN_BORDER_SIZE, MAX_BORDER_SIZE, result);
            if (min != null && max != null && max < min) {
                result.error("border.max-size must be >= border.min-size.");
            }
            Double from = requireDouble(cfg, "border.default-from", MIN_BORDER_SIZE, MAX_BORDER_SIZE, result);
            Double to = requireDouble(cfg, "border.default-to", MIN_BORDER_SIZE, MAX_BORDER_SIZE, result);
            Double reset = requireDouble(cfg, "border.reset-size", MIN_BORDER_SIZE, MAX_BORDER_SIZE, result);
            if (min != null && max != null && max >= min) {
                if (from != null && (from < min || from > max)) {
                    result.error("[border] default-from must be between min-size and max-size.");
                }
                if (to != null && (to < min || to > max)) {
                    result.error("[border] default-to must be between min-size and max-size.");
                }
                if (reset != null && (reset < min || reset > max)) {
                    result.error("[border] reset-size must be between min-size and max-size.");
                }
            }
            requireInt(cfg, "border.default-expand-seconds", 0, MAX_BORDER_EXPAND_SECONDS, result);
            requireDouble(cfg, "border.step", 0.1, MAX_BORDER_SIZE, result);
        }

        // Dimensions
        if (!cfg.isConfigurationSection("dimensions")) {
            result.error("[dimensions] Section is required.");
        } else {
            requireBoolean(cfg, "dimensions.nether-enabled", result);
            requireBoolean(cfg, "dimensions.end-enabled", result);
            requireBoolean(cfg, "dimensions.allow-op-bypass", result);
        }

        // Explosions
        if (!cfg.isConfigurationSection("explosions")) {
            result.error("[explosions] Section is required.");
        } else {
            requireBoolean(cfg, "explosions.terrain-grief", result);
            if (!cfg.isConfigurationSection("explosions.defaults")) {
                result.error("[explosions.defaults] Section is required.");
            } else {
                for (String type : EXPLOSION_TYPES) {
                    requireBoolean(cfg, "explosions.defaults." + type, result);
                }
            }
            if (!cfg.contains("explosions.worlds")) {
                result.error("[explosions.worlds] Section is required (use {} for none).");
            } else if (!cfg.isConfigurationSection("explosions.worlds")) {
                result.error("[explosions.worlds] Must be a map of world names to explosion overrides.");
            } else {
                ConfigurationSection worlds = cfg.getConfigurationSection("explosions.worlds");
                if (worlds != null) {
                    for (String worldName : worlds.getKeys(false)) {
                        if (worldName == null || worldName.isBlank()) {
                            result.error("[explosions.worlds] World keys must not be blank.");
                            continue;
                        }
                        if (!worlds.isConfigurationSection(worldName)) {
                            result.error("[explosions.worlds." + worldName + "] Must be a map of explosion type booleans.");
                            continue;
                        }
                        ConfigurationSection worldSection = worlds.getConfigurationSection(worldName);
                        if (worldSection == null) {
                            continue;
                        }
                        for (String rawType : worldSection.getKeys(false)) {
                            String normalized = Explosions.normalizeType(rawType);
                            if (normalized == null || !EXPLOSION_TYPES.contains(normalized)) {
                                result.error("[explosions.worlds." + worldName + "." + rawType
                                        + "] Unknown explosion type. Allowed: " + EXPLOSION_TYPES + ".");
                                continue;
                            }
                            Object value = worldSection.get(rawType);
                            if (!(value instanceof Boolean)) {
                                result.error("[explosions.worlds." + worldName + "." + rawType + "] Must be a boolean.");
                            }
                        }
                    }
                }
            }
        }

        // Sleep
        if (!cfg.isConfigurationSection("sleep")) {
            result.error("[sleep] Section is required.");
        } else {
            requireBoolean(cfg, "sleep.enabled", result);
            requireStringEnum(cfg, "sleep.mode", Set.of("single", "percentage"), result);
            requireInt(cfg, "sleep.percentage", 1, 100, result);
        }

        // Villagers
        if (!cfg.isConfigurationSection("villagers")) {
            result.error("[villagers] Section is required.");
        } else {
            requireStringEnum(cfg, "villagers.protection-mode",
                    Set.of("off", "except-zombies", "all"), result);
            requireBoolean(cfg, "villagers.instant-restock", result);
        }

        // Natural spawns
        if (!cfg.isConfigurationSection("spawns")) {
            result.error("[spawns] Section is required.");
        } else {
            requireBoolean(cfg, "spawns.block-natural-hostiles", result);
            requireBoolean(cfg, "spawns.block-natural-animals", result);
        }

        return result;
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static void requireBoolean(YamlConfiguration cfg, String path, ValidationResult result) {
        if (!cfg.contains(path)) {
            result.error(path + " is required (true/false).");
            return;
        }
        if (!(cfg.get(path) instanceof Boolean)) {
            result.error(path + " must be a boolean (true/false).");
        }
    }

    private static Integer requireInt(YamlConfiguration cfg, String path, int min, int max, ValidationResult result) {
        if (!cfg.contains(path)) {
            result.error(path + " is required (integer).");
            return null;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte)) {
            result.error(path + " must be an integer.");
            return null;
        }
        long value = ((Number) raw).longValue();
        if (value < min || value > max) {
            result.error(path + " must be between " + min + " and " + max + ".");
            return null;
        }
        return (int) value;
    }

    private static Double requireDouble(YamlConfiguration cfg, String path, double min, double max, ValidationResult result) {
        if (!cfg.contains(path)) {
            result.error(path + " is required (number).");
            return null;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof Number number)) {
            result.error(path + " must be a number.");
            return null;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            result.error(path + " must be a finite number.");
            return null;
        }
        if (value < min || value > max) {
            result.error(path + " must be between " + min + " and " + max + ".");
            return null;
        }
        return value;
    }

    private static void requireNonBlankString(YamlConfiguration cfg, String path, ValidationResult result) {
        if (!cfg.contains(path)) {
            result.error(path + " is required (string).");
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof String text) || text.isBlank()) {
            result.error(path + " must be a non-blank string.");
        }
    }

    private static void requireStringEnum(
            YamlConfiguration cfg,
            String path,
            Set<String> allowed,
            ValidationResult result
    ) {
        if (!cfg.contains(path)) {
            result.error(path + " is required (one of " + allowed + ").");
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof String text)) {
            result.error(path + " must be a string.");
            return;
        }
        String normalized = text.trim().toLowerCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            result.error(path + " must be one of " + allowed + " (got '" + text + "').");
        }
    }

    private static void requireIntList(
            YamlConfiguration cfg,
            String path,
            int min,
            int max,
            ValidationResult result
    ) {
        if (!cfg.contains(path)) {
            result.error(path + " is required (list of integers).");
            return;
        }
        Object raw = cfg.get(path);
        if (!(raw instanceof List<?> list)) {
            result.error(path + " must be a list of integers.");
            return;
        }
        int index = 0;
        for (Object item : list) {
            if (!(item instanceof Integer || item instanceof Long || item instanceof Short || item instanceof Byte)) {
                result.error(path + "[" + index + "] must be an integer.");
            } else {
                long value = ((Number) item).longValue();
                if (value < min || value > max) {
                    result.error(path + "[" + index + "] must be between " + min + " and " + max + ".");
                }
            }
            index++;
        }
    }
}
