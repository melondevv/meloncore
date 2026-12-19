package dev.melondev.meloncore.modules.defensive;

import java.util.Locale;
import java.util.Set;

/**
 * Pure command-string filter for world-seed style commands ({@code /seed}, {@code /locate},
 * {@code /locatebiome}), including namespaced forms and {@code /execute ... run} wrappers.
 */
public final class SeedCommandFilter {

    private SeedCommandFilter() {}

    public static boolean isBlocked(String rawMessage, Set<String> blockedCommands) {
        if (rawMessage == null || blockedCommands == null || blockedCommands.isEmpty()) {
            return false;
        }
        String trimmed = rawMessage.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return false;
        }
        String[] parts = trimmed.toLowerCase(Locale.ROOT).split("\\s+");
        if (parts.length == 0) {
            return false;
        }
        String root = stripNamespace(parts[0]);
        if (blockedCommands.contains(root)) {
            return true;
        }
        if ("execute".equals(root)) {
            for (int i = 1; i < parts.length; i++) {
                if ("run".equals(parts[i]) && i + 1 < parts.length) {
                    String nested = stripNamespace(parts[i + 1]);
                    if (blockedCommands.contains(nested)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static String stripNamespace(String command) {
        if (command == null) {
            return "";
        }
        String lower = command.trim().toLowerCase(Locale.ROOT);
        while (lower.startsWith("/")) {
            lower = lower.substring(1);
        }
        int colon = lower.indexOf(':');
        if (colon >= 0 && colon + 1 < lower.length()) {
            return lower.substring(colon + 1);
        }
        return lower;
    }

    public static String rootCommand(String rawMessage) {
        if (rawMessage == null) {
            return "";
        }
        String trimmed = rawMessage.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        int space = trimmed.indexOf(' ');
        String root = space >= 0 ? trimmed.substring(0, space) : trimmed;
        return stripNamespace(root);
    }
}
