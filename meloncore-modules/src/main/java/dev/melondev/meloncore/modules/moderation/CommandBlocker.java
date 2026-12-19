package dev.melondev.meloncore.modules.moderation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure command permission blacklist matcher supporting root commands, namespaced commands,
 * literal subcommand chains, and {@code *} argument wildcards.
 */
public final class CommandBlocker {

    private CommandBlocker() {}

    public static boolean isBlocked(List<String> patterns, String rawCommand) {
        if (patterns == null || patterns.isEmpty() || rawCommand == null || rawCommand.isBlank()) {
            return false;
        }
        String stripped = rawCommand.trim();
        while (stripped.startsWith("/")) {
            stripped = stripped.substring(1).trim();
        }
        if (stripped.isEmpty()) {
            return false;
        }
        String[] inputTokens = stripped.split("\\s+");
        for (String pattern : patterns) {
            if (pattern == null || pattern.isBlank()) {
                continue;
            }
            if (matches(pattern.trim(), inputTokens)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(String pattern, String[] inputTokens) {
        String[] patternTokens = pattern.split("\\s+");
        if (patternTokens.length == 0 || inputTokens.length == 0) {
            return false;
        }
        if (!labelMatches(patternTokens[0], inputTokens[0])) {
            return false;
        }
        if (patternTokens.length == 1) {
            return true;
        }
        for (int i = 1; i < patternTokens.length; i++) {
            if (i >= inputTokens.length) {
                return false;
            }
            String expected = patternTokens[i];
            if ("*".equals(expected)) {
                continue;
            }
            if (!expected.equalsIgnoreCase(inputTokens[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean labelMatches(String patternLabel, String inputLabel) {
        String pattern = patternLabel.toLowerCase(Locale.ROOT);
        String input = inputLabel.toLowerCase(Locale.ROOT);
        if (pattern.contains(":")) {
            return pattern.equals(input);
        }
        return pattern.equals(stripNamespace(input));
    }

    private static String stripNamespace(String label) {
        int colon = label.indexOf(':');
        return colon >= 0 && colon + 1 < label.length() ? label.substring(colon + 1) : label;
    }

    public static List<String> tokenizePattern(String pattern) {
        List<String> tokens = new ArrayList<>();
        if (pattern == null) {
            return tokens;
        }
        String trimmed = pattern.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return tokens;
        }
        for (String token : trimmed.split("\\s+")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }
}
