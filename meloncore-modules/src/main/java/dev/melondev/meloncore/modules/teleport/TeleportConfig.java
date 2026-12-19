package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable snapshot of {@code modules/teleport.yml}.
 * Parsing clamps defensively at runtime while {@link #validate(YamlConfiguration)} reports
 * malformed or out-of-range candidate files before a reload is allowed to swap state.
 */
public record TeleportConfig(
        int maxHomes,
        Set<String> blockedHomeWorlds,
        int tpaExpirySeconds,
        int warmupSeconds,
        double warmupCancelMoveDistance,
        boolean blockInCombat,
        Set<String> rtpWorlds,
        int rtpMinRadius,
        int rtpMaxRadius,
        int rtpCooldownSeconds,
        int rtpMaxAttempts,
        boolean respawnAtSpawn
) {

    public static final int DEFAULT_MAX_HOMES = 3;
    public static final int MAX_HOMES_LIMIT = 1000;
    public static final int DEFAULT_TPA_EXPIRY_SECONDS = 60;
    public static final int MAX_TPA_EXPIRY_SECONDS = 3600;
    public static final int DEFAULT_WARMUP_SECONDS = 3;
    public static final int MAX_WARMUP_SECONDS = 60;
    public static final double DEFAULT_CANCEL_MOVE_DISTANCE = 0.3;
    public static final double MIN_CANCEL_MOVE_DISTANCE = 0.05;
    public static final double MAX_CANCEL_MOVE_DISTANCE = 10.0;
    public static final int DEFAULT_RTP_MIN_RADIUS = 250;
    public static final int DEFAULT_RTP_MAX_RADIUS = 2500;
    public static final int MAX_RTP_RADIUS = 30000;
    public static final int DEFAULT_RTP_COOLDOWN_SECONDS = 30;
    public static final int MAX_RTP_COOLDOWN_SECONDS = 86400;
    public static final int DEFAULT_RTP_MAX_ATTEMPTS = 32;
    public static final int MAX_RTP_MAX_ATTEMPTS = 128;

    public TeleportConfig {
        Objects.requireNonNull(blockedHomeWorlds, "blockedHomeWorlds");
        Objects.requireNonNull(rtpWorlds, "rtpWorlds");
        blockedHomeWorlds = Set.copyOf(blockedHomeWorlds);
        rtpWorlds = Set.copyOf(rtpWorlds);
    }

    public static TeleportConfig defaults() {
        return new TeleportConfig(
                DEFAULT_MAX_HOMES,
                Set.of(),
                DEFAULT_TPA_EXPIRY_SECONDS,
                DEFAULT_WARMUP_SECONDS,
                DEFAULT_CANCEL_MOVE_DISTANCE,
                true,
                Set.of("world"),
                DEFAULT_RTP_MIN_RADIUS,
                DEFAULT_RTP_MAX_RADIUS,
                DEFAULT_RTP_COOLDOWN_SECONDS,
                DEFAULT_RTP_MAX_ATTEMPTS,
                false
        );
    }

    /**
     * Parses a configuration defensively, falling back to defaults and clamping values into
     * their supported ranges so live runtime code can never observe invalid settings.
     */
    public static TeleportConfig from(YamlConfiguration yaml) {
        if (yaml == null) {
            return defaults();
        }

        int maxHomes = clamp(intValue(yaml, "homes.max", DEFAULT_MAX_HOMES), 1, MAX_HOMES_LIMIT);
        Set<String> blockedWorlds = stringSetValue(yaml, "homes.blocked-worlds", Set.of());

        int tpaExpiry = clamp(intValue(yaml, "tpa.expiry-seconds", DEFAULT_TPA_EXPIRY_SECONDS),
                1, MAX_TPA_EXPIRY_SECONDS);
        int warmup = clamp(intValue(yaml, "teleport.warmup-seconds", DEFAULT_WARMUP_SECONDS),
                0, MAX_WARMUP_SECONDS);
        double cancelMove = clampDouble(doubleValue(yaml, "teleport.cancel-move-distance", DEFAULT_CANCEL_MOVE_DISTANCE),
                MIN_CANCEL_MOVE_DISTANCE, MAX_CANCEL_MOVE_DISTANCE);
        boolean blockInCombat = booleanValue(yaml, "teleport.block-in-combat", true);

        Set<String> rtpWorlds = stringSetValue(yaml, "rtp.worlds", Set.of("world"));
        int rtpMin = clamp(intValue(yaml, "rtp.min-radius", DEFAULT_RTP_MIN_RADIUS), 0, MAX_RTP_RADIUS);
        int rtpMax = clamp(intValue(yaml, "rtp.max-radius", DEFAULT_RTP_MAX_RADIUS), 1, MAX_RTP_RADIUS);
        if (rtpMax <= rtpMin) {
            if (rtpMin >= MAX_RTP_RADIUS) {
                rtpMin = MAX_RTP_RADIUS - 1;
                rtpMax = MAX_RTP_RADIUS;
            } else {
                rtpMax = rtpMin + 1;
            }
        }
        int rtpCooldown = clamp(intValue(yaml, "rtp.cooldown-seconds", DEFAULT_RTP_COOLDOWN_SECONDS),
                0, MAX_RTP_COOLDOWN_SECONDS);
        int rtpAttempts = clamp(intValue(yaml, "rtp.max-attempts", DEFAULT_RTP_MAX_ATTEMPTS),
                1, MAX_RTP_MAX_ATTEMPTS);
        boolean respawnAtSpawn = booleanValue(yaml, "spawn.respawn-at-spawn", false);

        return new TeleportConfig(
                maxHomes,
                blockedWorlds,
                tpaExpiry,
                warmup,
                cancelMove,
                blockInCombat,
                rtpWorlds,
                rtpMin,
                rtpMax,
                rtpCooldown,
                rtpAttempts,
                respawnAtSpawn
        );
    }

    /**
     * Validates a candidate config for staged hot-reload. Missing keys are valid and use defaults;
     * wrong types, wrong shapes, and out-of-range values are reported as errors.
     */
    public static ValidationResult validate(YamlConfiguration yaml) {
        Objects.requireNonNull(yaml, "yaml");
        ValidationResult result = ValidationResult.ok();

        if (sectionValid(yaml, "homes", result)) {
            validateInt(yaml, "homes.max", DEFAULT_MAX_HOMES, 1, MAX_HOMES_LIMIT, result);
            validateStringList(yaml, "homes.blocked-worlds", result);
        }
        if (sectionValid(yaml, "tpa", result)) {
            validateInt(yaml, "tpa.expiry-seconds", DEFAULT_TPA_EXPIRY_SECONDS, 1, MAX_TPA_EXPIRY_SECONDS, result);
        }
        if (sectionValid(yaml, "teleport", result)) {
            validateInt(yaml, "teleport.warmup-seconds", DEFAULT_WARMUP_SECONDS, 0, MAX_WARMUP_SECONDS, result);
            validateDouble(yaml, "teleport.cancel-move-distance",
                    MIN_CANCEL_MOVE_DISTANCE, MAX_CANCEL_MOVE_DISTANCE, result);
            validateBoolean(yaml, "teleport.block-in-combat", result);
        }
        if (sectionValid(yaml, "rtp", result)) {
            validateStringList(yaml, "rtp.worlds", result);
            Integer min = validateInt(yaml, "rtp.min-radius", DEFAULT_RTP_MIN_RADIUS, 0, MAX_RTP_RADIUS, result);
            Integer max = validateInt(yaml, "rtp.max-radius", DEFAULT_RTP_MAX_RADIUS, 1, MAX_RTP_RADIUS, result);
            if (min != null && max != null && max <= min) {
                result.error("rtp.max-radius must be greater than rtp.min-radius.");
            }
            validateInt(yaml, "rtp.cooldown-seconds", DEFAULT_RTP_COOLDOWN_SECONDS, 0, MAX_RTP_COOLDOWN_SECONDS, result);
            validateInt(yaml, "rtp.max-attempts", DEFAULT_RTP_MAX_ATTEMPTS, 1, MAX_RTP_MAX_ATTEMPTS, result);
        }
        if (sectionValid(yaml, "spawn", result)) {
            validateBoolean(yaml, "spawn.respawn-at-spawn", result);
        }

        return result;
    }

    public boolean isWorldBlocked(String worldName) {
        return worldName != null && blockedHomeWorlds.contains(worldName.toLowerCase(Locale.ROOT));
    }

    /**
     * An empty whitelist or a {@code "*"} entry allows RTP in every world.
     */
    public boolean isRtpWorldAllowed(String worldName) {
        if (worldName == null) {
            return false;
        }
        if (rtpWorlds.isEmpty() || rtpWorlds.contains("*")) {
            return true;
        }
        return rtpWorlds.contains(worldName.toLowerCase(Locale.ROOT));
    }

    private static boolean sectionValid(YamlConfiguration yaml, String path, ValidationResult result) {
        if (!yaml.contains(path)) {
            return true;
        }
        if (!yaml.isConfigurationSection(path)) {
            result.error(path + " must be a configuration section.");
            return false;
        }
        return true;
    }

    private static Integer validateInt(
            YamlConfiguration yaml, String path, int fallback, int min, int max, ValidationResult result) {
        if (!yaml.contains(path)) {
            return fallback;
        }
        Object raw = rawValue(yaml, path);
        if (!(raw instanceof Integer value)) {
            result.error(path + " must be an integer between " + min + " and " + max
                    + " (got " + describe(raw) + ").");
            return null;
        }
        if (value < min || value > max) {
            result.error(path + " must be between " + min + " and " + max + " (got " + value + ").");
            return null;
        }
        return value;
    }

    private static void validateDouble(YamlConfiguration yaml, String path, double min, double max, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = rawValue(yaml, path);
        if (!(raw instanceof Number number)) {
            result.error(path + " must be a number between " + min + " and " + max
                    + " (got " + describe(raw) + ").");
            return;
        }
        double value = number.doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value) || value < min || value > max) {
            result.error(path + " must be between " + min + " and " + max + " (got " + value + ").");
        }
    }

    private static void validateBoolean(YamlConfiguration yaml, String path, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = rawValue(yaml, path);
        if (!(raw instanceof Boolean)) {
            result.error(path + " must be a boolean (true/false) (got " + describe(raw) + ").");
        }
    }

    private static void validateStringList(YamlConfiguration yaml, String path, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = rawValue(yaml, path);
        if (!(raw instanceof List<?> list)) {
            result.error(path + " must be a list of strings.");
            return;
        }
        for (Object entry : list) {
            if (!(entry instanceof String text) || text.isBlank()) {
                result.error(path + " entries must be non-blank strings.");
                return;
            }
        }
    }

    private static String describe(Object raw) {
        if (raw == null) {
            return "null";
        }
        return raw.getClass().getSimpleName() + " '" + raw + "'";
    }

    private static Object rawValue(YamlConfiguration yaml, String path) {
        try {
            return yaml.get(path);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static int intValue(YamlConfiguration yaml, String path, int fallback) {
        Object raw = rawValue(yaml, path);
        if (raw instanceof Number number) {
            return number.intValue();
        }
        return fallback;
    }

    private static double doubleValue(YamlConfiguration yaml, String path, double fallback) {
        Object raw = rawValue(yaml, path);
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            if (!Double.isNaN(value) && !Double.isInfinite(value)) {
                return value;
            }
        }
        return fallback;
    }

    private static boolean booleanValue(YamlConfiguration yaml, String path, boolean fallback) {
        Object raw = rawValue(yaml, path);
        if (raw instanceof Boolean value) {
            return value;
        }
        return fallback;
    }

    private static Set<String> stringSetValue(YamlConfiguration yaml, String path, Set<String> fallback) {
        Object raw = rawValue(yaml, path);
        if (!(raw instanceof List<?> list)) {
            return fallback;
        }
        Set<String> values = new LinkedHashSet<>();
        for (Object entry : list) {
            if (entry instanceof String text) {
                String trimmed = text.trim();
                if (!trimmed.isEmpty()) {
                    values.add(trimmed.toLowerCase(Locale.ROOT));
                }
            }
        }
        return values;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
