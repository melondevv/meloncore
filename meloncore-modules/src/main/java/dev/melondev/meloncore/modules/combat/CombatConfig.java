package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable, validated snapshot of {@code modules/combat.yml}.
 * <p>
 * Every accessor in {@link #parse(YamlConfiguration)} defensively falls back to the documented
 * default when a value is missing or malformed, while {@link #validate(YamlConfiguration)}
 * reports every malformed or out-of-range field so staged hot-reloads can roll back cleanly.
 */
public record CombatConfig(
        boolean allowOpBypass,
        boolean pvpDefaultEnabled,
        TaggingConfig tagging,
        LoggingConfig logging,
        RestrictionsConfig restrictions,
        TweaksConfig tweaks,
        Map<String, String> messages
) {

    public static final int CONFIG_SCHEMA_VERSION = 1;
    private static final Pattern SOUND_KEY_PATTERN = Pattern.compile("^[a-z0-9_.-]+(:[a-z0-9_./-]+)?$");
    private static final Set<String> UNSCALABLE_CAUSES = Set.of("VOID", "KILL", "SUICIDE");

    public enum WorldMode { BLACKLIST, WHITELIST }

    public enum CommandMode { BLACKLIST, WHITELIST }

    public enum DamageKind {
        MACE("mace"),
        CRYSTAL("crystal"),
        TNT_MINECART("tnt-minecart"),
        FALL("fall"),
        ARROW("arrow");

        private final String configKey;

        DamageKind(String configKey) {
            this.configKey = configKey;
        }

        public String configKey() {
            return configKey;
        }

        public static DamageKind fromConfigKey(String key) {
            if (key == null) {
                return null;
            }
            for (DamageKind kind : values()) {
                if (kind.configKey.equals(key.toLowerCase(Locale.ROOT))
                        || kind.name().equalsIgnoreCase(key)) {
                    return kind;
                }
            }
            return null;
        }
    }

    public record TaggingConfig(
            boolean enabled,
            Duration duration,
            boolean tagMobs,
            WorldMode worldMode,
            Set<String> worlds,
            DisplayConfig display
    ) {
        public boolean isWorldAllowed(String worldName) {
            String normalized = worldName == null ? "" : worldName.toLowerCase(Locale.ROOT);
            if (worldMode == WorldMode.WHITELIST) {
                return worlds.contains(normalized);
            }
            return !worlds.contains(normalized);
        }
    }

    public record DisplayConfig(boolean bossBar, boolean actionBar, int updateTicks) {
        public boolean anyEnabled() {
            return bossBar || actionBar;
        }
    }

    public record LoggingConfig(
            boolean enabled,
            boolean dropInventory,
            boolean dropXp,
            boolean lightningEffect,
            boolean notifyStaffOnRejoin,
            BanConfig ban
    ) {}

    public record BanConfig(boolean enabled, Duration duration, String reason) {}

    public record RestrictionsConfig(
            CommandMode commandMode,
            List<String> commandList,
            boolean blockEnderPearls,
            boolean blockChorusFruit,
            boolean blockElytra,
            boolean blockRiptide,
            boolean blockFlight,
            boolean blockGamemodeChange,
            boolean blockPluginTeleports,
            boolean regionBarrier
    ) {
        /** Returns true when the raw command is blocked in combat mode. */
        public boolean isCommandBlocked(String rawCommandMessage) {
            return CombatRestrictions.isCommandBlocked(commandMode, commandList, rawCommandMessage);
        }
    }

    public record TweaksConfig(
            int shieldDisableCooldownTicks,
            DamageConfig damage,
            KillSoundConfig killSound,
            ProtectionConfig newbieProtection,
            NakedProtectionConfig nakedProtection
    ) {}

    public record DamageConfig(Map<String, Double> multipliers, Map<DamageKind, Double> caps) {
        public double multiplier(String causeName) {
            if (causeName == null) {
                return 1.0;
            }
            return multipliers.getOrDefault(causeName.toUpperCase(Locale.ROOT), 1.0);
        }

        public double cap(DamageKind kind) {
            if (kind == null) {
                return 0.0;
            }
            return caps.getOrDefault(kind, 0.0);
        }
    }

    public record KillSoundConfig(boolean enabled, String soundKey, float volume, float pitch) {}

    public record ProtectionConfig(
            boolean enabled,
            Duration duration,
            boolean dropOnAttack,
            boolean blockIncomingPvp
    ) {}

    public record NakedProtectionConfig(
            boolean enabled,
            boolean dropOnAttack,
            boolean blockIncomingPvp
    ) {}

    public static final Map<String, String> DEFAULT_MESSAGES = buildDefaultMessages();

    private static final CombatConfig DEFAULTS = new CombatConfig(
            false,
            true,
            new TaggingConfig(
                    true,
                    Duration.ofSeconds(15),
                    false,
                    WorldMode.BLACKLIST,
                    Set.of(),
                    new DisplayConfig(true, false, 10)
            ),
            new LoggingConfig(
                    true,
                    true,
                    true,
                    true,
                    true,
                    new BanConfig(false, Duration.ofSeconds(3600), "Combat logging")
            ),
            new RestrictionsConfig(
                    CommandMode.BLACKLIST,
                    List.of("tpa", "tpahere", "tpaccept", "tpyes", "tpdeny", "tpno", "tpaall", "tp", "tphere",
                            "teleport", "home", "spawn", "warp", "rtp", "back", "msg", "tell", "whisper",
                            "reply", "r", "mail", "w", "leave", "logout", "hub", "lobby"),
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true
            ),
            new TweaksConfig(
                    100,
                    new DamageConfig(Map.of(), Map.of()),
                    new KillSoundConfig(true, "minecraft:entity.player.death", 0.8f, 1.15f),
                    new ProtectionConfig(true, Duration.ofSeconds(86400), true, true),
                    new NakedProtectionConfig(true, true, true)
            ),
            DEFAULT_MESSAGES
    );

    public static CombatConfig defaults() {
        return DEFAULTS;
    }

    public String message(String key) {
        String configured = messages.get(key);
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        return DEFAULT_MESSAGES.getOrDefault(key, key);
    }

    public static CombatConfig parse(YamlConfiguration yaml) {
        if (yaml == null) {
            return DEFAULTS;
        }
        boolean allowOpBypass = bool(yaml, "bypass.allow-op", false);
        boolean pvpDefault = bool(yaml, "pvp.default-enabled", true);

        TaggingConfig tagging = new TaggingConfig(
                bool(yaml, "tagging.enabled", true),
                Duration.ofSeconds(intVal(yaml, "tagging.duration-seconds", 15, 1, 3600)),
                bool(yaml, "tagging.tag-mobs", false),
                parseWorldMode(yaml.getString("tagging.world-mode"), WorldMode.BLACKLIST),
                parseStringSet(yaml, "tagging.worlds"),
                new DisplayConfig(
                        bool(yaml, "tagging.display.boss-bar", true),
                        bool(yaml, "tagging.display.action-bar", false),
                        intVal(yaml, "tagging.display.update-ticks", 10, 1, 200)
                )
        );

        LoggingConfig logging = new LoggingConfig(
                bool(yaml, "logging.enabled", true),
                bool(yaml, "logging.drop-inventory", true),
                bool(yaml, "logging.drop-xp", true),
                bool(yaml, "logging.lightning-effect", true),
                bool(yaml, "logging.notify-staff-on-rejoin", true),
                new BanConfig(
                        bool(yaml, "logging.ban.enabled", false),
                        Duration.ofSeconds(intVal(yaml, "logging.ban.duration-seconds", 3600, 1, 31_536_000)),
                        str(yaml, "logging.ban.reason", "Combat logging")
                )
        );

        RestrictionsConfig restrictions = new RestrictionsConfig(
                parseCommandMode(yaml.getString("restrictions.commands.mode"), CommandMode.BLACKLIST),
                parseCommandList(yaml, "restrictions.commands.list",
                        List.of("tpa", "tpahere", "tpaccept", "tpyes", "tpdeny", "tpno", "tpaall", "tp", "tphere",
                                "teleport", "home", "spawn", "warp", "rtp", "back", "msg", "tell", "whisper",
                                "reply", "r", "mail", "w", "leave", "logout", "hub", "lobby")),
                bool(yaml, "restrictions.block-ender-pearls", true),
                bool(yaml, "restrictions.block-chorus-fruit", true),
                bool(yaml, "restrictions.block-elytra", true),
                bool(yaml, "restrictions.block-riptide", true),
                bool(yaml, "restrictions.block-flight", true),
                bool(yaml, "restrictions.block-gamemode-change", true),
                bool(yaml, "restrictions.block-plugin-teleports", true),
                bool(yaml, "restrictions.region-barrier", true)
        );

        Map<String, Double> multipliers = new LinkedHashMap<>();
        ConfigurationSection multSection = yaml.getConfigurationSection("tweaks.damage.multipliers");
        if (multSection != null) {
            for (String key : multSection.getKeys(false)) {
                if (multSection.isConfigurationSection(key)) {
                    continue;
                }
                String cause = key.toUpperCase(Locale.ROOT);
                if (UNSCALABLE_CAUSES.contains(cause)) {
                    continue;
                }
                double value = multSection.getDouble(key, 1.0);
                if (Double.isFinite(value) && value >= 0.0 && value <= 10.0) {
                    multipliers.put(cause, value);
                }
            }
        }
        Map<DamageKind, Double> caps = new LinkedHashMap<>();
        ConfigurationSection capSection = yaml.getConfigurationSection("tweaks.damage.caps");
        if (capSection != null) {
            for (String key : capSection.getKeys(false)) {
                DamageKind kind = DamageKind.fromConfigKey(key);
                if (kind == null) {
                    continue;
                }
                double value = capSection.getDouble(key, 0.0);
                if (Double.isFinite(value) && value >= 0.0 && value <= 1000.0) {
                    caps.put(kind, value);
                }
            }
        }

        TweaksConfig tweaks = new TweaksConfig(
                intVal(yaml, "tweaks.shield-disable-cooldown-ticks", 100, 0, 72_000),
                new DamageConfig(Collections.unmodifiableMap(multipliers), Collections.unmodifiableMap(caps)),
                new KillSoundConfig(
                        bool(yaml, "tweaks.kill-sound.enabled", true),
                        str(yaml, "tweaks.kill-sound.key", "minecraft:entity.player.death"),
                        (float) dbl(yaml, "tweaks.kill-sound.volume", 0.8, 0.0, 5.0),
                        (float) dbl(yaml, "tweaks.kill-sound.pitch", 1.15, 0.5, 2.0)
                ),
                new ProtectionConfig(
                        bool(yaml, "tweaks.newbie-protection.enabled", true),
                        Duration.ofSeconds(intVal(yaml, "tweaks.newbie-protection.duration-seconds", 86400, 1, 31_536_000)),
                        bool(yaml, "tweaks.newbie-protection.drop-on-attack", true),
                        bool(yaml, "tweaks.newbie-protection.block-incoming-pvp", true)
                ),
                new NakedProtectionConfig(
                        bool(yaml, "tweaks.naked-protection.enabled", true),
                        bool(yaml, "tweaks.naked-protection.drop-on-attack", true),
                        bool(yaml, "tweaks.naked-protection.block-incoming-pvp", true)
                )
        );

        Map<String, String> messages = new LinkedHashMap<>(DEFAULT_MESSAGES);
        ConfigurationSection messageSection = yaml.getConfigurationSection("messages");
        if (messageSection != null) {
            for (String key : messageSection.getKeys(true)) {
                if (messageSection.isConfigurationSection(key)) {
                    continue;
                }
                String value = messageSection.getString(key);
                if (value != null) {
                    messages.put(key, value);
                }
            }
        }

        return new CombatConfig(
                allowOpBypass,
                pvpDefault,
                tagging,
                logging,
                restrictions,
                tweaks,
                Collections.unmodifiableMap(messages)
        );
    }

    public static ValidationResult validate(YamlConfiguration yaml) {
        ValidationResult result = ValidationResult.ok();
        if (yaml == null) {
            return result;
        }

        if (yaml.contains("schema-version")) {
            requireInt(yaml, "schema-version", 1, 1000, result);
        }
        requireBooleanIfPresent(yaml, "bypass.allow-op", result);
        requireBooleanIfPresent(yaml, "pvp.default-enabled", result);

        // Tagging
        requireBooleanIfPresent(yaml, "tagging.enabled", result);
        requireIntIfPresent(yaml, "tagging.duration-seconds", 1, 3600, result);
        requireBooleanIfPresent(yaml, "tagging.tag-mobs", result);
        if (yaml.contains("tagging.world-mode")) {
            Object raw = yaml.get("tagging.world-mode");
            if (!(raw instanceof String s) || parseWorldModeOrNull(s) == null) {
                result.error("[modules/combat.yml] tagging.world-mode must be BLACKLIST or WHITELIST.");
            }
        }
        requireStringListIfPresent(yaml, "tagging.worlds", true, result);
        requireBooleanIfPresent(yaml, "tagging.display.boss-bar", result);
        requireBooleanIfPresent(yaml, "tagging.display.action-bar", result);
        requireIntIfPresent(yaml, "tagging.display.update-ticks", 1, 200, result);

        // Logging
        requireBooleanIfPresent(yaml, "logging.enabled", result);
        requireBooleanIfPresent(yaml, "logging.drop-inventory", result);
        requireBooleanIfPresent(yaml, "logging.drop-xp", result);
        requireBooleanIfPresent(yaml, "logging.lightning-effect", result);
        requireBooleanIfPresent(yaml, "logging.notify-staff-on-rejoin", result);
        requireBooleanIfPresent(yaml, "logging.ban.enabled", result);
        requireIntIfPresent(yaml, "logging.ban.duration-seconds", 1, 31_536_000, result);
        requireNonBlankStringIfPresent(yaml, "logging.ban.reason", result);

        // Restrictions
        if (yaml.contains("restrictions.commands.mode")) {
            Object raw = yaml.get("restrictions.commands.mode");
            if (!(raw instanceof String s) || parseCommandModeOrNull(s) == null) {
                result.error("[modules/combat.yml] restrictions.commands.mode must be BLACKLIST or WHITELIST.");
            }
        }
        requireStringListIfPresent(yaml, "restrictions.commands.list", true, result);
        requireBooleanIfPresent(yaml, "restrictions.block-ender-pearls", result);
        requireBooleanIfPresent(yaml, "restrictions.block-chorus-fruit", result);
        requireBooleanIfPresent(yaml, "restrictions.block-elytra", result);
        requireBooleanIfPresent(yaml, "restrictions.block-riptide", result);
        requireBooleanIfPresent(yaml, "restrictions.block-flight", result);
        requireBooleanIfPresent(yaml, "restrictions.block-gamemode-change", result);
        requireBooleanIfPresent(yaml, "restrictions.block-plugin-teleports", result);
        requireBooleanIfPresent(yaml, "restrictions.region-barrier", result);

        // Tweaks
        requireIntIfPresent(yaml, "tweaks.shield-disable-cooldown-ticks", 0, 72_000, result);

        if (yaml.contains("tweaks.damage.caps")) {
            ConfigurationSection caps = yaml.getConfigurationSection("tweaks.damage.caps");
            if (caps == null) {
                result.error("[modules/combat.yml] tweaks.damage.caps must be a YAML section.");
            } else {
                for (String key : caps.getKeys(false)) {
                    if (DamageKind.fromConfigKey(key) == null) {
                        result.error("[modules/combat.yml] Unknown damage cap key '" + key
                                + "' (allowed: mace, crystal, tnt-minecart, fall, arrow).");
                        continue;
                    }
                    Object raw = caps.get(key);
                    if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())
                            || number.doubleValue() < 0.0 || number.doubleValue() > 1000.0) {
                        result.error("[modules/combat.yml] tweaks.damage.caps." + key
                                + " must be a number between 0 and 1000.");
                    }
                }
            }
        }
        if (yaml.contains("tweaks.damage.multipliers")) {
            ConfigurationSection mult = yaml.getConfigurationSection("tweaks.damage.multipliers");
            if (mult == null) {
                result.error("[modules/combat.yml] tweaks.damage.multipliers must be a YAML section.");
            } else {
                for (String key : mult.getKeys(false)) {
                    String upper = key.toUpperCase(Locale.ROOT);
                    if (UNSCALABLE_CAUSES.contains(upper)) {
                        result.error("[modules/combat.yml] tweaks.damage.multipliers may not scale " + upper + ".");
                        continue;
                    }
                    if (!isKnownDamageCause(upper)) {
                        result.error("[modules/combat.yml] Unknown damage cause '" + key + "' in multipliers.");
                        continue;
                    }
                    Object raw = mult.get(key);
                    if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())
                            || number.doubleValue() < 0.0 || number.doubleValue() > 10.0) {
                        result.error("[modules/combat.yml] tweaks.damage.multipliers." + key
                                + " must be a number between 0 and 10.");
                    }
                }
            }
        }

        requireBooleanIfPresent(yaml, "tweaks.kill-sound.enabled", result);
        requireSoundKeyIfPresent(yaml, "tweaks.kill-sound.key", result);
        requireDoubleIfPresent(yaml, "tweaks.kill-sound.volume", 0.0, 5.0, result);
        requireDoubleIfPresent(yaml, "tweaks.kill-sound.pitch", 0.5, 2.0, result);

        requireBooleanIfPresent(yaml, "tweaks.newbie-protection.enabled", result);
        requireIntIfPresent(yaml, "tweaks.newbie-protection.duration-seconds", 1, 31_536_000, result);
        requireBooleanIfPresent(yaml, "tweaks.newbie-protection.drop-on-attack", result);
        requireBooleanIfPresent(yaml, "tweaks.newbie-protection.block-incoming-pvp", result);

        requireBooleanIfPresent(yaml, "tweaks.naked-protection.enabled", result);
        requireBooleanIfPresent(yaml, "tweaks.naked-protection.drop-on-attack", result);
        requireBooleanIfPresent(yaml, "tweaks.naked-protection.block-incoming-pvp", result);

        if (yaml.contains("messages")) {
            ConfigurationSection messageSection = yaml.getConfigurationSection("messages");
            if (messageSection == null) {
                result.error("[modules/combat.yml] messages must be a YAML section.");
            } else {
                for (String key : messageSection.getKeys(true)) {
                    if (messageSection.isConfigurationSection(key)) {
                        continue;
                    }
                    Object raw = messageSection.get(key);
                    if (!(raw instanceof String)) {
                        result.error("[modules/combat.yml] messages." + key + " must be a string.");
                    }
                }
            }
        }

        return result;
    }

    private static boolean isKnownDamageCause(String name) {
        try {
            org.bukkit.event.entity.EntityDamageEvent.DamageCause.valueOf(name);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static WorldMode parseWorldMode(String raw, WorldMode fallback) {
        WorldMode parsed = parseWorldModeOrNull(raw);
        return parsed == null ? fallback : parsed;
    }

    private static WorldMode parseWorldModeOrNull(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return WorldMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static CommandMode parseCommandMode(String raw, CommandMode fallback) {
        CommandMode parsed = parseCommandModeOrNull(raw);
        return parsed == null ? fallback : parsed;
    }

    private static CommandMode parseCommandModeOrNull(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return CommandMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean bool(YamlConfiguration yaml, String path, boolean fallback) {
        Object raw = yaml.get(path);
        return raw instanceof Boolean b ? b : fallback;
    }

    private static int intVal(YamlConfiguration yaml, String path, int fallback, int min, int max) {
        Object raw = yaml.get(path);
        if (!(raw instanceof Number number)) {
            return fallback;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value != Math.rint(value)) {
            return fallback;
        }
        long asLong = (long) value;
        if (asLong < min || asLong > max) {
            return fallback;
        }
        return (int) asLong;
    }

    private static double dbl(YamlConfiguration yaml, String path, double fallback, double min, double max) {
        Object raw = yaml.get(path);
        if (!(raw instanceof Number number)) {
            return fallback;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value < min || value > max) {
            return fallback;
        }
        return value;
    }

    private static String str(YamlConfiguration yaml, String path, String fallback) {
        Object raw = yaml.get(path);
        return raw instanceof String s && !s.isBlank() ? s : fallback;
    }

    private static Set<String> parseStringSet(YamlConfiguration yaml, String path) {
        List<?> raw = yaml.getList(path);
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (Object item : raw) {
            if (item instanceof String s && !s.isBlank()) {
                values.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }
        return Collections.unmodifiableSet(values);
    }

    private static List<String> parseCommandList(YamlConfiguration yaml, String path, List<String> fallback) {
        List<?> raw = yaml.getList(path);
        if (raw == null) {
            return fallback;
        }
        List<String> normalized = new ArrayList<>();
        for (Object item : raw) {
            if (item instanceof String s) {
                String command = CombatRestrictions.normalizeCommand(s);
                if (!command.isEmpty() && !normalized.contains(command)) {
                    normalized.add(command);
                }
            }
        }
        return Collections.unmodifiableList(normalized);
    }

    private static void requireBooleanIfPresent(YamlConfiguration yaml, String path, ValidationResult result) {
        if (yaml.contains(path) && !(yaml.get(path) instanceof Boolean)) {
            result.error("[modules/combat.yml] " + path + " must be true or false.");
        }
    }

    private static void requireInt(YamlConfiguration yaml, String path, int min, int max, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = yaml.get(path);
        if (!(raw instanceof Number number)) {
            result.error("[modules/combat.yml] " + path + " must be an integer between " + min + " and " + max + ".");
            return;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value != Math.rint(value)
                || value < min || value > max) {
            result.error("[modules/combat.yml] " + path + " must be an integer between " + min + " and " + max + ".");
        }
    }

    private static void requireIntIfPresent(YamlConfiguration yaml, String path, int min, int max, ValidationResult result) {
        requireInt(yaml, path, min, max, result);
    }

    private static void requireDoubleIfPresent(YamlConfiguration yaml, String path, double min, double max, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = yaml.get(path);
        if (!(raw instanceof Number number)) {
            result.error("[modules/combat.yml] " + path + " must be a number between " + min + " and " + max + ".");
            return;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value < min || value > max) {
            result.error("[modules/combat.yml] " + path + " must be a number between " + min + " and " + max + ".");
        }
    }

    private static void requireStringListIfPresent(
            YamlConfiguration yaml,
            String path,
            boolean allowEmpty,
            ValidationResult result
    ) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = yaml.get(path);
        if (!(raw instanceof List<?> list)) {
            result.error("[modules/combat.yml] " + path + " must be a YAML list of strings.");
            return;
        }
        if (!allowEmpty && list.isEmpty()) {
            result.error("[modules/combat.yml] " + path + " must contain at least one entry.");
        }
        for (Object item : list) {
            if (!(item instanceof String s) || s.isBlank()) {
                result.error("[modules/combat.yml] " + path + " entries must be non-blank strings.");
                return;
            }
        }
    }

    private static void requireNonBlankStringIfPresent(YamlConfiguration yaml, String path, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = yaml.get(path);
        if (!(raw instanceof String s) || s.isBlank()) {
            result.error("[modules/combat.yml] " + path + " must be a non-blank string.");
        }
    }

    private static void requireSoundKeyIfPresent(YamlConfiguration yaml, String path, ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = yaml.get(path);
        if (!(raw instanceof String s) || s.isBlank()
                || !SOUND_KEY_PATTERN.matcher(s.trim().toLowerCase(Locale.ROOT)).matches()) {
            result.error("[modules/combat.yml] " + path
                    + " must be a valid sound key such as 'minecraft:entity.player.death'.");
        }
    }

    private static Map<String, String> buildDefaultMessages() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("boss-bar-format", "<#FB7185><bold>COMBAT</bold> <#9CA3AF>| <#E5E7EB><seconds>s <#9CA3AF>vs <#E5E7EB><opponent>");
        map.put("action-bar-format", "<#FB7185>Combat <#9CA3AF>| <#E5E7EB><seconds>s <#9CA3AF>left");
        map.put("logout-broadcast", "<prefix><#FB7185><player> <#E5E7EB>logged out during combat and was eliminated.");
        map.put("ban-message", "<prefix><#FB7185>You are combat-banned for <#E5E7EB><seconds>s <#FB7185>(<reason>).");
        map.put("ban-expired", "<prefix><#5CE65C>Your combat-log ban has expired. Welcome back!");
        map.put("rejoin-staff", "<prefix><#FBBF24><player> <#E5E7EB>rejoined after their combat-log ban expired.");
        map.put("rejoin-banned-staff", "<prefix><#FB7185><player> <#E5E7EB>tried to rejoin while combat-banned.");
        map.put("command-blocked", "<prefix><#FB7185>You cannot use that command while in combat.");
        map.put("command-blocked-specific", "<prefix><#FB7185><restriction> is disabled while in combat.");
        map.put("restriction-ender-pearl", "Ender pearls");
        map.put("restriction-chorus-fruit", "Chorus fruit");
        map.put("restriction-elytra", "Elytra flight");
        map.put("restriction-riptide", "Riptide");
        map.put("restriction-flight", "Flight");
        map.put("restriction-gamemode", "Changing gamemode");
        map.put("restriction-teleport", "Teleporting");
        map.put("player-not-found", "<prefix><#FB7185>Player '<player>' is not online.");
        map.put("untag-success", "<prefix><#5CE65C>Removed combat tag from <#E5E7EB><player><#5CE65C>.");
        map.put("untag-target", "<prefix><#FBBF24>Your combat tag was removed by staff.");
        map.put("untag-none", "<prefix><#9CA3AF><player> was not in combat.");
        map.put("pvp-enabled", "<prefix><#5CE65C>Global PvP has been enabled by <#E5E7EB><player><#5CE65C>.");
        map.put("pvp-disabled", "<prefix><#FB7185>Global PvP has been disabled by <#E5E7EB><player><#FB7185>.");
        map.put("pvp-broadcast-enabled", "<prefix><#5CE65C>Global PvP is now <bold>ENABLED</bold><#5CE65C>.");
        map.put("pvp-broadcast-disabled", "<prefix><#FB7185>Global PvP is now <bold>DISABLED</bold><#FB7185>.");
        map.put("pvp-status-enabled", "<prefix><#5CE65C>Global PvP: <#E5E7EB>ENABLED");
        map.put("pvp-status-disabled", "<prefix><#FB7185>Global PvP: <#E5E7EB>DISABLED");
        map.put("pvp-usage", "<prefix><#FB7185>Usage: <#E5E7EB>/pvp <on|off|toggle|status>");
        map.put("combat-status-header", "<prefix><#5CE65C>Combat status:");
        map.put("combat-status-pvp", "<#9CA3AF> • Global PvP: <#E5E7EB><state>");
        map.put("combat-status-self", "<#9CA3AF> • Your tag: <#E5E7EB><seconds>s remaining <#9CA3AF>(<reason>)");
        map.put("combat-status-self-none", "<#9CA3AF> • Your tag: <#5CE65C>none");
        map.put("combat-status-tagged-count", "<#9CA3AF> • Tagged players: <#E5E7EB><count>");
        map.put("combat-usage", "<prefix><#FB7185>Usage: <#E5E7EB>/melon combat [status|untag <player>|pvp <on|off|toggle>]");
        map.put("newbie-protection", "<prefix><#5CE65C>Newbie protection is active — you cannot be attacked by players until you attack someone.");
        map.put("newbie-protection-dropped", "<prefix><#FBBF24>Your newbie protection has ended because you attacked another player.");
        map.put("naked-protection", "<prefix><#5CE65C>Naked protection is active until you equip armor or attack another player.");
        return Collections.unmodifiableMap(map);
    }

    // Exposed for tests validating the "never scale KILL/VOID" invariant.
    public static boolean isUnscalableDamageCause(String causeName) {
        return causeName != null && UNSCALABLE_CAUSES.contains(causeName.toUpperCase(Locale.ROOT));
    }
}
