package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable parsed representation of {@code modules/defensive.yml} plus strict validation
 * used by {@code ConfigManager}'s staged hot-reload before any live state is swapped.
 */
public final class DefensiveSettings {

    public static final String DEFAULT_WORLD_DEFAULTS_PATH = "config/paper-world-defaults.yml";
    public static final Set<String> DEFAULT_TRACKED_ORES = Set.of("diamond_ore", "deepslate_diamond_ore", "ancient_debris");
    public static final Set<String> DEFAULT_BLOCKED_COMMANDS = Set.of("seed", "locate", "locatebiome");

    public enum Strictness { LENIENT, NORMAL, STRICT }

    public enum BreachMode { CANCEL, ALERT_ONLY }

    public record AntiFreecam(
            boolean enabled,
            Strictness strictness,
            double maxDistance,
            boolean checkBlockBreak,
            boolean checkBlockPlace,
            boolean checkContainerInteract,
            boolean checkMeleeAttack
    ) {}

    public record AntiXray(
            boolean auditorEnabled,
            String worldDefaultsPath,
            boolean oreRateEnabled,
            long oreWindowMs,
            int oreAlertThreshold,
            long oreAlertCooldownMs,
            Set<String> trackedMaterials
    ) {}

    public record AntiEsp(
            boolean enabled,
            boolean hideSpectators,
            boolean hideInvisibleEntities,
            boolean maskHealth,
            boolean maskAbsorption,
            boolean maskEquipment
    ) {}

    public record BreachGuard(boolean enabled, long swapWindowMs, BreachMode mode) {}

    public record AntiDrain(boolean enabled, long protectWindowMs, int maxTrackedBlocks) {}

    public record TripwireGuard(boolean enabled, long windowMs, int maxDisarmsPerWindow) {}

    public record AntiAlt(
            boolean enabled,
            int maxAccountsPerIp,
            boolean alertOnly,
            Set<UUID> exemptUuids,
            Set<String> exemptIpHashes
    ) {}

    public record SeedGuard(boolean enabled, Set<String> blockedCommands) {}

    public record XaeroAdvisory(boolean enabled, boolean fairPlay, boolean disableMinimap) {}

    private final long alertCooldownMs;
    private final boolean allowOpBypass;
    private final AntiFreecam antiFreecam;
    private final AntiXray antiXray;
    private final AntiEsp antiEsp;
    private final BreachGuard breachGuard;
    private final AntiDrain antiDrain;
    private final TripwireGuard tripwireGuard;
    private final AntiAlt antiAlt;
    private final SeedGuard seedGuard;
    private final XaeroAdvisory xaeroAdvisory;

    public DefensiveSettings(
            long alertCooldownMs,
            boolean allowOpBypass,
            AntiFreecam antiFreecam,
            AntiXray antiXray,
            AntiEsp antiEsp,
            BreachGuard breachGuard,
            AntiDrain antiDrain,
            TripwireGuard tripwireGuard,
            AntiAlt antiAlt,
            SeedGuard seedGuard,
            XaeroAdvisory xaeroAdvisory
    ) {
        this.alertCooldownMs = alertCooldownMs;
        this.allowOpBypass = allowOpBypass;
        this.antiFreecam = antiFreecam;
        this.antiXray = antiXray;
        this.antiEsp = antiEsp;
        this.breachGuard = breachGuard;
        this.antiDrain = antiDrain;
        this.tripwireGuard = tripwireGuard;
        this.antiAlt = antiAlt;
        this.seedGuard = seedGuard;
        this.xaeroAdvisory = xaeroAdvisory;
    }

    public long alertCooldownMs() { return alertCooldownMs; }
    public boolean allowOpBypass() { return allowOpBypass; }
    public AntiFreecam antiFreecam() { return antiFreecam; }
    public AntiXray antiXray() { return antiXray; }
    public AntiEsp antiEsp() { return antiEsp; }
    public BreachGuard breachGuard() { return breachGuard; }
    public AntiDrain antiDrain() { return antiDrain; }
    public TripwireGuard tripwireGuard() { return tripwireGuard; }
    public AntiAlt antiAlt() { return antiAlt; }
    public SeedGuard seedGuard() { return seedGuard; }
    public XaeroAdvisory xaeroAdvisory() { return xaeroAdvisory; }

    public static DefensiveSettings defaults() {
        return from(new YamlConfiguration());
    }

    public static DefensiveSettings from(YamlConfiguration cfg) {
        if (cfg == null) {
            cfg = new YamlConfiguration();
        }

        long alertCooldownMs = longVal(cfg, "alerts.cooldown-ms", 5000L, 0L, 600_000L);
        boolean allowOpBypass = boolVal(cfg, "permissions.allow-op-bypass", false);

        AntiFreecam antiFreecam = new AntiFreecam(
                boolVal(cfg, "anti-freecam.enabled", true),
                strictnessVal(cfg),
                doubleVal(cfg, "anti-freecam.max-distance", 6.5d, 1.5d, 12.0d),
                boolVal(cfg, "anti-freecam.check-block-break", true),
                boolVal(cfg, "anti-freecam.check-block-place", true),
                boolVal(cfg, "anti-freecam.check-container-interact", true),
                boolVal(cfg, "anti-freecam.check-melee-attack", true)
        );

        long oreWindowSeconds = longVal(cfg, "anti-xray.ore-rate.window-seconds", 60L, 1L, 3600L);
        AntiXray antiXray = new AntiXray(
                boolVal(cfg, "anti-xray.auditor-enabled", true),
                safeRelativePath(stringVal(cfg, "anti-xray.world-defaults-path", DEFAULT_WORLD_DEFAULTS_PATH)),
                boolVal(cfg, "anti-xray.ore-rate.enabled", true),
                oreWindowSeconds * 1000L,
                intVal(cfg, "anti-xray.ore-rate.alert-threshold", 6, 1, 1000),
                longVal(cfg, "anti-xray.ore-rate.alert-cooldown-ms", 30_000L, 0L, 600_000L),
                stringSet(cfg, "anti-xray.ore-rate.tracked-materials", DEFAULT_TRACKED_ORES, false)
        );

        AntiEsp antiEsp = new AntiEsp(
                boolVal(cfg, "anti-esp.enabled", true),
                boolVal(cfg, "anti-esp.hide-spectators", true),
                boolVal(cfg, "anti-esp.hide-invisible-entities", true),
                boolVal(cfg, "anti-esp.mask-health", true),
                boolVal(cfg, "anti-esp.mask-absorption", true),
                boolVal(cfg, "anti-esp.mask-equipment", true)
        );

        BreachMode mode;
        try {
            mode = BreachMode.valueOf(stringVal(cfg, "breach-guard.mode", "CANCEL").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            mode = BreachMode.CANCEL;
        }
        BreachGuard breachGuard = new BreachGuard(
                boolVal(cfg, "breach-guard.enabled", true),
                longVal(cfg, "breach-guard.swap-window-ms", 80L, 1L, 1000L),
                mode
        );

        AntiDrain antiDrain = new AntiDrain(
                boolVal(cfg, "anti-draining.enabled", true),
                longVal(cfg, "anti-draining.protect-window-ms", 30_000L, 1000L, 600_000L),
                intVal(cfg, "anti-draining.max-tracked-blocks", 4096, 16, 100_000)
        );

        TripwireGuard tripwireGuard = new TripwireGuard(
                boolVal(cfg, "tripwire-guard.enabled", true),
                longVal(cfg, "tripwire-guard.window-ms", 1000L, 50L, 60_000L),
                intVal(cfg, "tripwire-guard.max-disarms-per-window", 2, 1, 100)
        );

        Set<UUID> exemptUuids = new LinkedHashSet<>();
        for (String raw : cfg.getStringList("anti-alt.exempt-uuids")) {
            if (raw == null) {
                continue;
            }
            try {
                exemptUuids.add(UUID.fromString(raw.trim()));
            } catch (IllegalArgumentException ignored) {
                // Invalid entries are rejected by validate(); skip defensively when parsing live state
            }
        }
        Set<String> exemptHashes = new LinkedHashSet<>();
        for (String raw : cfg.getStringList("anti-alt.exempt-ip-hashes")) {
            if (raw != null && !raw.isBlank()) {
                exemptHashes.add(raw.trim().toLowerCase(Locale.ROOT));
            }
        }
        AntiAlt antiAlt = new AntiAlt(
                boolVal(cfg, "anti-alt.enabled", true),
                intVal(cfg, "anti-alt.max-accounts-per-ip", 3, 1, 50),
                boolVal(cfg, "anti-alt.alert-only", true),
                Set.copyOf(exemptUuids),
                Set.copyOf(exemptHashes)
        );

        SeedGuard seedGuard = new SeedGuard(
                boolVal(cfg, "seed-guard.enabled", true),
                stringSet(cfg, "seed-guard.blocked-commands", DEFAULT_BLOCKED_COMMANDS, true)
        );

        XaeroAdvisory xaeroAdvisory = new XaeroAdvisory(
                boolVal(cfg, "xaero-advisory.enabled", true),
                boolVal(cfg, "xaero-advisory.fair-play", true),
                boolVal(cfg, "xaero-advisory.disable-minimap", false)
        );

        return new DefensiveSettings(
                alertCooldownMs,
                allowOpBypass,
                antiFreecam,
                antiXray,
                antiEsp,
                breachGuard,
                antiDrain,
                tripwireGuard,
                antiAlt,
                seedGuard,
                xaeroAdvisory
        );
    }

    public static ValidationResult validate(YamlConfiguration cfg) {
        ValidationResult result = ValidationResult.ok();
        if (cfg == null) {
            return result.error("Configuration is null.");
        }

        Object schema = cfg.get("schema-version");
        if (schema != null) {
            if (!(schema instanceof Number number) || number.longValue() != 1L || number.doubleValue() != 1.0d) {
                result.error("schema-version must be the integer 1.");
            }
        }

        checkSections(cfg, result, "alerts", "permissions", "anti-freecam", "anti-xray", "anti-xray.ore-rate",
                "anti-esp", "breach-guard", "anti-draining", "tripwire-guard", "anti-alt", "seed-guard", "xaero-advisory");

        checkBoolean(cfg, result, "enabled");
        for (String path : List.of(
                "permissions.allow-op-bypass",
                "anti-freecam.enabled",
                "anti-freecam.check-block-break",
                "anti-freecam.check-block-place",
                "anti-freecam.check-container-interact",
                "anti-freecam.check-melee-attack",
                "anti-xray.auditor-enabled",
                "anti-xray.ore-rate.enabled",
                "anti-esp.enabled",
                "anti-esp.hide-spectators",
                "anti-esp.hide-invisible-entities",
                "anti-esp.mask-health",
                "anti-esp.mask-absorption",
                "anti-esp.mask-equipment",
                "breach-guard.enabled",
                "anti-draining.enabled",
                "tripwire-guard.enabled",
                "anti-alt.enabled",
                "anti-alt.alert-only",
                "seed-guard.enabled",
                "xaero-advisory.enabled",
                "xaero-advisory.fair-play",
                "xaero-advisory.disable-minimap"
        )) {
            checkBoolean(cfg, result, path);
        }

        checkIntRange(cfg, result, "alerts.cooldown-ms", 0L, 600_000L);
        checkIntRange(cfg, result, "anti-xray.ore-rate.window-seconds", 1L, 3600L);
        checkIntRange(cfg, result, "anti-xray.ore-rate.alert-threshold", 1L, 1000L);
        checkIntRange(cfg, result, "anti-xray.ore-rate.alert-cooldown-ms", 0L, 600_000L);
        checkIntRange(cfg, result, "breach-guard.swap-window-ms", 1L, 1000L);
        checkIntRange(cfg, result, "anti-draining.protect-window-ms", 1000L, 600_000L);
        checkIntRange(cfg, result, "anti-draining.max-tracked-blocks", 16L, 100_000L);
        checkIntRange(cfg, result, "tripwire-guard.window-ms", 50L, 60_000L);
        checkIntRange(cfg, result, "tripwire-guard.max-disarms-per-window", 1L, 100L);
        checkIntRange(cfg, result, "anti-alt.max-accounts-per-ip", 1L, 50L);

        checkDoubleRange(cfg, result, "anti-freecam.max-distance", 1.5d, 12.0d);

        checkString(cfg, result, "anti-freecam.strictness");
        Object strictness = cfg.get("anti-freecam.strictness");
        if (strictness != null) {
            if (!(strictness instanceof String s)) {
                result.error("anti-freecam.strictness must be one of LENIENT, NORMAL, STRICT.");
            } else {
                try {
                    Strictness.valueOf(s.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    result.error("anti-freecam.strictness must be one of LENIENT, NORMAL, STRICT (got '" + s + "').");
                }
            }
        }

        Object mode = cfg.get("breach-guard.mode");
        if (mode != null) {
            if (!(mode instanceof String s)) {
                result.error("breach-guard.mode must be CANCEL or ALERT_ONLY.");
            } else {
                try {
                    BreachMode.valueOf(s.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    result.error("breach-guard.mode must be CANCEL or ALERT_ONLY (got '" + s + "').");
                }
            }
        }

        Object worldPath = cfg.get("anti-xray.world-defaults-path");
        if (worldPath != null) {
            if (!(worldPath instanceof String s) || s.isBlank()) {
                result.error("anti-xray.world-defaults-path must be a non-empty relative path.");
            } else if (s.length() > 256 || !isSafeRelativePath(s)) {
                result.error("anti-xray.world-defaults-path must stay inside the server directory (no absolute paths or '..').");
            }
        }

        checkStringList(cfg, result, "anti-xray.ore-rate.tracked-materials", 1, 64);
        checkStringList(cfg, result, "seed-guard.blocked-commands", 1, 32);
        Object blockedRaw = cfg.get("seed-guard.blocked-commands");
        if (blockedRaw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String s && s.isBlank()) {
                    result.error("seed-guard.blocked-commands entries must be non-empty command names.");
                    break;
                }
                if (item instanceof String s && s.trim().contains(" ")) {
                    result.error("seed-guard.blocked-commands entries must be single command names without spaces.");
                    break;
                }
            }
        }

        Object exemptUuidsRaw = cfg.get("anti-alt.exempt-uuids");
        if (exemptUuidsRaw != null) {
            if (!(exemptUuidsRaw instanceof List<?> list)) {
                result.error("anti-alt.exempt-uuids must be a list of UUID strings.");
            } else {
                for (Object item : list) {
                    if (!(item instanceof String s)) {
                        result.error("anti-alt.exempt-uuids entries must be UUID strings.");
                        break;
                    }
                    try {
                        UUID.fromString(s.trim());
                    } catch (IllegalArgumentException ex) {
                        result.error("anti-alt.exempt-uuids contains an invalid UUID: '" + s + "'.");
                        break;
                    }
                }
            }
        }

        Object exemptHashesRaw = cfg.get("anti-alt.exempt-ip-hashes");
        if (exemptHashesRaw != null) {
            if (!(exemptHashesRaw instanceof List<?> list)) {
                result.error("anti-alt.exempt-ip-hashes must be a list of salted hash strings.");
            } else {
                for (Object item : list) {
                    if (!(item instanceof String s) || s.isBlank()) {
                        result.error("anti-alt.exempt-ip-hashes entries must be non-empty salted hash strings.");
                        break;
                    }
                }
            }
        }

        return result;
    }

    private static void checkSections(YamlConfiguration cfg, ValidationResult result, String... paths) {
        for (String path : paths) {
            Object value = cfg.get(path);
            if (value != null && !(value instanceof ConfigurationSection)) {
                result.error(path + " must be a YAML section.");
            }
        }
    }

    private static void checkBoolean(YamlConfiguration cfg, ValidationResult result, String path) {
        Object value = cfg.get(path);
        if (value != null && !(value instanceof Boolean)) {
            result.error(path + " must be a boolean (true/false).");
        }
    }

    private static void checkIntRange(YamlConfiguration cfg, ValidationResult result, String path, long min, long max) {
        Object value = cfg.get(path);
        if (value == null) {
            return;
        }
        if (!(value instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue())) {
            result.error(path + " must be an integer between " + min + " and " + max + ".");
            return;
        }
        long parsed = number.longValue();
        if (parsed < min || parsed > max) {
            result.error(path + " must be between " + min + " and " + max + " (got " + parsed + ").");
        }
    }

    private static void checkDoubleRange(YamlConfiguration cfg, ValidationResult result, String path, double min, double max) {
        Object value = cfg.get(path);
        if (value == null) {
            return;
        }
        if (!(value instanceof Number number)) {
            result.error(path + " must be a number between " + min + " and " + max + ".");
            return;
        }
        double parsed = number.doubleValue();
        if (Double.isNaN(parsed) || Double.isInfinite(parsed) || parsed < min || parsed > max) {
            result.error(path + " must be between " + min + " and " + max + ".");
        }
    }

    private static void checkString(YamlConfiguration cfg, ValidationResult result, String path) {
        Object value = cfg.get(path);
        if (value != null && !(value instanceof String)) {
            result.error(path + " must be a string.");
        }
    }

    private static void checkStringList(YamlConfiguration cfg, ValidationResult result, String path, int min, int max) {
        Object value = cfg.get(path);
        if (value == null) {
            return;
        }
        if (!(value instanceof List<?> list)) {
            result.error(path + " must be a list of strings.");
            return;
        }
        if (list.size() < min) {
            result.error(path + " must contain at least " + min + " entry.");
        }
        if (list.size() > max) {
            result.error(path + " must contain at most " + max + " entries.");
        }
        for (Object item : list) {
            if (!(item instanceof String s) || s.isBlank()) {
                result.error(path + " entries must be non-blank strings.");
                break;
            }
        }
    }

    private static boolean boolVal(YamlConfiguration cfg, String path, boolean def) {
        Object value = cfg.get(path);
        return value instanceof Boolean b ? b : def;
    }

    private static long longVal(YamlConfiguration cfg, String path, long def, long min, long max) {
        Object value = cfg.get(path);
        long raw = value instanceof Number n ? n.longValue() : def;
        return clamp(raw, min, max);
    }

    private static int intVal(YamlConfiguration cfg, String path, int def, int min, int max) {
        Object value = cfg.get(path);
        long raw = value instanceof Number n ? n.longValue() : def;
        return (int) clamp(raw, min, max);
    }

    private static double doubleVal(YamlConfiguration cfg, String path, double def, double min, double max) {
        Object value = cfg.get(path);
        double raw = value instanceof Number n ? n.doubleValue() : def;
        if (Double.isNaN(raw) || Double.isInfinite(raw)) {
            raw = def;
        }
        return Math.max(min, Math.min(max, raw));
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String stringVal(YamlConfiguration cfg, String path, String def) {
        Object value = cfg.get(path);
        return value instanceof String s && !s.isBlank() ? s : def;
    }

    private static Strictness strictnessVal(YamlConfiguration cfg) {
        String raw = stringVal(cfg, "anti-freecam.strictness", "NORMAL");
        try {
            return Strictness.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Strictness.NORMAL;
        }
    }

    private static String safeRelativePath(String raw) {
        if (raw == null || raw.isBlank() || !isSafeRelativePath(raw)) {
            return DEFAULT_WORLD_DEFAULTS_PATH;
        }
        return raw.trim();
    }

    private static boolean isSafeRelativePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("/") || trimmed.startsWith("\\") || trimmed.contains("\u0000")) {
            return false;
        }
        try {
            Path path = Path.of(trimmed);
            if (path.isAbsolute()) {
                return false;
            }
            for (Path part : path) {
                if ("..".equals(part.toString())) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static Set<String> stringSet(YamlConfiguration cfg, String path, Set<String> defaults, boolean stripLeadingSlash) {
        Object value = cfg.get(path);
        if (!(value instanceof List<?> list)) {
            return defaults;
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof String s)) {
                continue;
            }
            String cleaned = s.trim().toLowerCase(Locale.ROOT);
            if (stripLeadingSlash && cleaned.startsWith("/")) {
                cleaned = cleaned.substring(1);
            }
            if (!cleaned.isEmpty()) {
                out.add(cleaned);
            }
        }
        return out.isEmpty() ? defaults : Set.copyOf(out);
    }
}
