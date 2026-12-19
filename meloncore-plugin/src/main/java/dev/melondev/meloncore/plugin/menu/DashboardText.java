package dev.melondev.meloncore.plugin.menu;

import java.util.Optional;

/**
 * Small pure helpers for safely embedding player/audit text into MiniMessage strings.
 */
final class DashboardText {

    private DashboardText() {
    }

    static String escape(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        return input.replace("\\", "\\\\").replace("<", "\\<");
    }

    static String safe(String input) {
        if (input == null || input.isBlank()) {
            return "-";
        }
        return escape(input);
    }

    static Optional<String> safePlayerName(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (!trimmed.matches("[A-Za-z0-9_]{1,16}")) {
            return Optional.empty();
        }
        return Optional.of(trimmed);
    }

    static String formatSeconds(long seconds) {
        long safe = Math.max(0L, seconds);
        if (safe < 60L) {
            return safe + "s";
        }
        long minutes = safe / 60L;
        long remainingSeconds = safe % 60L;
        if (minutes < 60L) {
            return minutes + "m " + remainingSeconds + "s";
        }
        long hours = minutes / 60L;
        long remainingMinutes = minutes % 60L;
        return hours + "h " + remainingMinutes + "m";
    }
}
