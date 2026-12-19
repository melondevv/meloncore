package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable typed view of {@code modules/moderation.yml} plus strict staged-reload validation.
 */
public record ModerationConfig(
        boolean allowOpBypass,
        String defaultBanReason,
        String defaultMuteReason,
        String defaultKickReason,
        boolean chatFilterEnabled,
        long chatCooldownMillis,
        List<String> blockedWords,
        boolean commandBlockerEnabled,
        List<String> blockedCommands,
        String defaultBroadcastMode,
        int titleFadeInTicks,
        int titleStayTicks,
        int titleFadeOutTicks,
        boolean vanishContainerPreview,
        boolean maintenanceEnabled,
        String maintenanceKickMessage,
        boolean whitelistEnabled,
        String whitelistKickMessage,
        boolean saveMirrorOnQuit
) {

    public static final String DEFAULT_BAN_REASON = "Breaking server rules";
    public static final String DEFAULT_MUTE_REASON = "Disruptive behavior";
    public static final String DEFAULT_KICK_REASON = "Kicked by staff";
    public static final String DEFAULT_MAINTENANCE_MESSAGE =
            "<#FB7185>Server is currently under maintenance. Please try again soon.";
    public static final String DEFAULT_WHITELIST_MESSAGE =
            "<#FB7185>You are not on the whitelist for this server.";
    public static final String DEFAULT_BROADCAST_MODE = "chat";

    private static final long MAX_COOLDOWN_MILLIS = 600_000L;
    private static final int MAX_TITLE_TICKS = 200;
    private static final Set<String> BROADCAST_MODES = Set.of("chat", "title", "actionbar");

    public ModerationConfig {
        blockedWords = blockedWords == null ? List.of() : List.copyOf(blockedWords);
        blockedCommands = blockedCommands == null ? List.of() : List.copyOf(blockedCommands);
        defaultBroadcastMode = normalizeMode(defaultBroadcastMode);
    }

    public static ModerationConfig from(YamlConfiguration cfg) {
        if (cfg == null) {
            return defaults();
        }
        return new ModerationConfig(
                cfg.getBoolean("punishments.allow-op-bypass", false),
                readString(cfg, "punishments.default-ban-reason", DEFAULT_BAN_REASON),
                readString(cfg, "punishments.default-mute-reason", DEFAULT_MUTE_REASON),
                readString(cfg, "punishments.default-kick-reason", DEFAULT_KICK_REASON),
                cfg.getBoolean("chat-filter.enabled", true),
                clampLong(cfg.getLong("chat-filter.cooldown-millis", 1500L), 0L, MAX_COOLDOWN_MILLIS),
                readStringList(cfg, "chat-filter.blocked-words"),
                cfg.getBoolean("command-blocker.enabled", true),
                readStringList(cfg, "command-blocker.blocked-commands"),
                normalizeMode(cfg.getString("broadcast.default-mode", DEFAULT_BROADCAST_MODE)),
                clampInt(cfg.getInt("broadcast.title-fade-in-ticks", 10), 0, MAX_TITLE_TICKS),
                clampInt(cfg.getInt("broadcast.title-stay-ticks", 60), 0, MAX_TITLE_TICKS),
                clampInt(cfg.getInt("broadcast.title-fade-out-ticks", 10), 0, MAX_TITLE_TICKS),
                cfg.getBoolean("vanish.container-preview", true),
                cfg.getBoolean("maintenance.enabled", false),
                readString(cfg, "maintenance.kick-message", DEFAULT_MAINTENANCE_MESSAGE),
                cfg.getBoolean("whitelist-plus.enabled", false),
                readString(cfg, "whitelist-plus.kick-message", DEFAULT_WHITELIST_MESSAGE),
                cfg.getBoolean("inventory.save-mirror-on-quit", true)
        );
    }

    public static ModerationConfig defaults() {
        return new ModerationConfig(
                false,
                DEFAULT_BAN_REASON,
                DEFAULT_MUTE_REASON,
                DEFAULT_KICK_REASON,
                true,
                1500L,
                List.of(),
                true,
                List.of("op", "deop", "stop"),
                DEFAULT_BROADCAST_MODE,
                10,
                60,
                10,
                true,
                false,
                DEFAULT_MAINTENANCE_MESSAGE,
                false,
                DEFAULT_WHITELIST_MESSAGE,
                true
        );
    }

    public static ValidationResult validate(YamlConfiguration cfg) {
        ValidationResult result = ValidationResult.ok();
        if (cfg == null) {
            result.error("Configuration candidate is null.");
            return result;
        }

        checkBoolean(cfg, "enabled", result);
        if (cfg.contains("schema-version") && !cfg.isInt("schema-version")) {
            result.error("Key 'schema-version' must be an integer.");
        }

        checkBoolean(cfg, "punishments.allow-op-bypass", result);
        checkNonBlankString(cfg, "punishments.default-ban-reason", result);
        checkNonBlankString(cfg, "punishments.default-mute-reason", result);
        checkNonBlankString(cfg, "punishments.default-kick-reason", result);

        checkBoolean(cfg, "chat-filter.enabled", result);
        if (cfg.contains("chat-filter.cooldown-millis")) {
            if (!cfg.isInt("chat-filter.cooldown-millis")) {
                result.error("Key 'chat-filter.cooldown-millis' must be an integer.");
            } else {
                int value = cfg.getInt("chat-filter.cooldown-millis");
                if (value < 0 || value > MAX_COOLDOWN_MILLIS) {
                    result.error("Key 'chat-filter.cooldown-millis' must be between 0 and " + MAX_COOLDOWN_MILLIS + ".");
                }
            }
        }
        checkStringList(cfg, "chat-filter.blocked-words", 64, result);

        checkBoolean(cfg, "command-blocker.enabled", result);
        checkStringList(cfg, "command-blocker.blocked-commands", 128, result);

        if (cfg.contains("broadcast.default-mode")) {
            Object raw = cfg.get("broadcast.default-mode");
            if (!(raw instanceof String mode) || !BROADCAST_MODES.contains(mode.trim().toLowerCase(Locale.ROOT))) {
                result.error("Key 'broadcast.default-mode' must be one of: chat, title, actionbar.");
            }
        }
        checkTicks(cfg, "broadcast.title-fade-in-ticks", result);
        checkTicks(cfg, "broadcast.title-stay-ticks", result);
        checkTicks(cfg, "broadcast.title-fade-out-ticks", result);

        checkBoolean(cfg, "vanish.container-preview", result);

        checkBoolean(cfg, "maintenance.enabled", result);
        checkNonBlankString(cfg, "maintenance.kick-message", result);

        checkBoolean(cfg, "whitelist-plus.enabled", result);
        checkNonBlankString(cfg, "whitelist-plus.kick-message", result);

        checkBoolean(cfg, "inventory.save-mirror-on-quit", result);

        return result;
    }

    private static void checkBoolean(YamlConfiguration cfg, String key, ValidationResult result) {
        if (cfg.contains(key) && !cfg.isBoolean(key)) {
            result.error("Key '" + key + "' must be a boolean (true/false).");
        }
    }

    private static void checkNonBlankString(YamlConfiguration cfg, String key, ValidationResult result) {
        if (!cfg.contains(key)) {
            return;
        }
        Object raw = cfg.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            result.error("Key '" + key + "' must be a non-blank string.");
        } else if (text.length() > 512) {
            result.error("Key '" + key + "' must be 512 characters or fewer.");
        }
    }

    private static void checkStringList(
            YamlConfiguration cfg,
            String key,
            int maxLength,
            ValidationResult result
    ) {
        if (!cfg.contains(key)) {
            return;
        }
        Object raw = cfg.get(key);
        if (!(raw instanceof List<?> list)) {
            result.error("Key '" + key + "' must be a list of strings.");
            return;
        }
        for (Object element : list) {
            if (!(element instanceof String text) || text.isBlank()) {
                result.error("Key '" + key + "' contains an empty or non-string entry.");
                continue;
            }
            if (text.length() > maxLength) {
                result.error("Key '" + key + "' entry exceeds " + maxLength + " characters.");
            }
        }
    }

    private static void checkTicks(YamlConfiguration cfg, String key, ValidationResult result) {
        if (!cfg.contains(key)) {
            return;
        }
        if (!cfg.isInt(key)) {
            result.error("Key '" + key + "' must be an integer.");
            return;
        }
        int value = cfg.getInt(key);
        if (value < 0 || value > MAX_TITLE_TICKS) {
            result.error("Key '" + key + "' must be between 0 and " + MAX_TITLE_TICKS + ".");
        }
    }

    private static String readString(YamlConfiguration cfg, String path, String fallback) {
        String value = cfg.getString(path);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static List<String> readStringList(YamlConfiguration cfg, String path) {
        List<?> raw = cfg.getList(path);
        if (raw == null) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (Object element : raw) {
            if (element instanceof String text && !text.isBlank()) {
                values.add(text.trim());
            }
        }
        return List.copyOf(values);
    }

    private static String normalizeMode(String mode) {
        if (mode == null) {
            return DEFAULT_BROADCAST_MODE;
        }
        String normalized = mode.trim().toLowerCase(Locale.ROOT);
        return BROADCAST_MODES.contains(normalized) ? normalized : DEFAULT_BROADCAST_MODE;
    }

    private static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
