package dev.melondev.meloncore.modules.stats;

import java.util.Locale;

/**
 * Human-friendly formatting for statistics values across chat and GUI surfaces.
 */
final class StatsFormat {

    private StatsFormat() {}

    static String metricValue(StatsMetric metric, double value) {
        if (metric == StatsMetric.KDR) {
            return String.format(Locale.ROOT, "%.2f", value);
        }
        if (metric == StatsMetric.PLAYTIME) {
            return playtime((long) Math.max(0.0d, value));
        }
        return String.format(Locale.ROOT, "%,d", (long) value);
    }

    static String achievementProgress(String metricKey, double value) {
        String normalized = metricKey == null ? "" : metricKey.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if ("kdr".equals(normalized) || "kd".equals(normalized) || "kill-death-ratio".equals(normalized)) {
            return String.format(Locale.ROOT, "%.2f", value);
        }
        if ("playtime".equals(normalized) || "playtime-seconds".equals(normalized)
                || "play-time".equals(normalized) || "time".equals(normalized)) {
            return playtime((long) Math.max(0.0d, value));
        }
        return String.format(Locale.ROOT, "%,d", (long) value);
    }

    static String playtime(long totalSeconds) {
        long seconds = Math.max(0L, totalSeconds);
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        long secs = seconds % 60L;
        if (hours > 0L) {
            return hours + "h " + minutes + "m " + secs + "s";
        }
        if (minutes > 0L) {
            return minutes + "m " + secs + "s";
        }
        return secs + "s";
    }
}
