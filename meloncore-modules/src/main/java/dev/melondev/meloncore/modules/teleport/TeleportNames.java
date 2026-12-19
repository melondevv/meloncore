package dev.melondev.meloncore.modules.teleport;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Shared validation and normalization helpers for home, warp, and permission identifiers.
 */
public final class TeleportNames {

    private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,24}");
    private static final Pattern PERMISSION_PATTERN = Pattern.compile("[A-Za-z0-9_.*-]{1,100}");
    private static final Pattern MATERIAL_PATTERN = Pattern.compile("[A-Za-z0-9_]{1,64}");

    private TeleportNames() {
    }

    public static boolean isValidName(String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    public static String normalize(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT);
    }

    /**
     * Validates a raw identifier and returns its canonical lowercase form.
     */
    public static Optional<String> parseName(String raw) {
        if (!isValidName(raw)) {
            return Optional.empty();
        }
        return Optional.of(normalize(raw));
    }

    /**
     * Empty permission strings mean "no per-warp permission required".
     */
    public static boolean isValidPermission(String permission) {
        if (permission == null || permission.isEmpty()) {
            return true;
        }
        return PERMISSION_PATTERN.matcher(permission).matches();
    }

    public static boolean isValidMaterialKey(String materialKey) {
        return materialKey != null && MATERIAL_PATTERN.matcher(materialKey).matches();
    }
}
