package dev.melondev.meloncore.modules.combat;

import java.util.Collection;
import java.util.Locale;

/**
 * Pure command matching helpers for combat restrictions.
 * <p>
 * Command names are compared without their leading slash, arguments, or namespace prefix so
 * {@code /essentials:home} and {@code /home} both match a configured {@code home} entry.
 */
public final class CombatRestrictions {

    private CombatRestrictions() {}

    /**
     * Normalizes a raw command message or configured command token to a bare lowercase command name.
     * Examples: {@code "/essentials:home Steve"} -> {@code "home"}, {@code "minecraft:tp"} -> {@code "tp"}.
     */
    public static String normalizeCommand(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        int whitespace = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                whitespace = i;
                break;
            }
        }
        String token = whitespace >= 0 ? trimmed.substring(0, whitespace) : trimmed;
        int namespace = token.indexOf(':');
        if (namespace >= 0 && namespace + 1 < token.length()) {
            token = token.substring(namespace + 1);
        }
        return token.toLowerCase(Locale.ROOT);
    }

    /**
     * Returns true when {@code rawCommand} should be blocked under the supplied mode and list.
     * An empty BLACKLIST never blocks; an empty WHITELIST blocks every command while tagged.
     */
    public static boolean isCommandBlocked(
            CombatConfig.CommandMode mode,
            Collection<String> configuredCommands,
            String rawCommand
    ) {
        if (mode == null) {
            return false;
        }
        String command = normalizeCommand(rawCommand);
        if (command.isEmpty()) {
            return false;
        }
        boolean listed = false;
        if (configuredCommands != null) {
            for (String entry : configuredCommands) {
                if (command.equals(normalizeCommand(entry))) {
                    listed = true;
                    break;
                }
            }
        }
        return mode == CombatConfig.CommandMode.WHITELIST ? !listed : listed;
    }
}
