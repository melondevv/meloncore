package dev.melondev.meloncore.modules.kits;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable, validated snapshot of {@code modules/kits.yml}.
 */
public record KitSettings(
        OverflowMode overflowMode,
        boolean starterKitOnFirstJoin,
        String starterKitId,
        String defaultIcon,
        long defaultCooldownSeconds,
        boolean defaultPermissionRequired,
        int maxItemsPerKit,
        int maxKits
) {

    public static final long MAX_COOLDOWN_SECONDS = 31_536_000L; // 365 days
    public static final int MAX_ITEMS_CAP = 45;
    public static final int MAX_KITS_CAP = 1000;

    public KitSettings {
        overflowMode = overflowMode == null ? OverflowMode.DROP_AT_FEET : overflowMode;
        starterKitId = KitId.normalize(starterKitId).orElse("starter");
        defaultIcon = sanitizeIcon(defaultIcon);
        defaultCooldownSeconds = Math.max(0L, Math.min(defaultCooldownSeconds, MAX_COOLDOWN_SECONDS));
        maxItemsPerKit = Math.max(1, Math.min(maxItemsPerKit, MAX_ITEMS_CAP));
        maxKits = Math.max(1, Math.min(maxKits, MAX_KITS_CAP));
    }

    public static KitSettings defaults() {
        return parse(new YamlConfiguration());
    }

    public static KitSettings parse(YamlConfiguration config) {
        Objects.requireNonNull(config, "config");
        OverflowMode mode = OverflowMode.parse(config.getString("settings.overflow-mode", "DROP_AT_FEET"))
                .orElse(OverflowMode.DROP_AT_FEET);
        boolean starterOnJoin = readBoolean(config, "settings.starter-kit-on-first-join", true);
        String starterKit = config.getString("settings.starter-kit", "starter");
        String icon = config.getString("defaults.icon", "CHEST");
        long cooldown = readLong(config, "defaults.cooldown-seconds", 3600L);
        boolean permissionRequired = readBoolean(config, "defaults.permission-required", true);
        int maxItems = readInt(config, "limits.max-items-per-kit", MAX_ITEMS_CAP);
        int maxKits = readInt(config, "limits.max-kits", 100);
        return new KitSettings(mode, starterOnJoin, starterKit, icon, cooldown, permissionRequired, maxItems, maxKits);
    }

    public static String sanitizeIcon(String icon) {
        if (icon == null) {
            return "CHEST";
        }
        String trimmed = icon.trim().toUpperCase(Locale.ROOT);
        if (trimmed.isEmpty() || !trimmed.matches("[A-Z0-9_]+")) {
            return "CHEST";
        }
        return trimmed;
    }

    private static boolean readBoolean(YamlConfiguration config, String path, boolean fallback) {
        Object raw = config.get(path);
        return raw instanceof Boolean value ? value : fallback;
    }

    private static long readLong(YamlConfiguration config, String path, long fallback) {
        Object raw = config.get(path);
        if (raw instanceof Number number) {
            return number.longValue();
        }
        return fallback;
    }

    private static int readInt(YamlConfiguration config, String path, int fallback) {
        Object raw = config.get(path);
        if (raw instanceof Number number) {
            return number.intValue();
        }
        return fallback;
    }
}
