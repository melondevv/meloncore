package dev.melondev.meloncore.modules.moderation;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses and formats compact staff-friendly durations such as {@code 10m}, {@code 2h},
 * {@code 7d}, or combined forms like {@code 1d12h}.
 */
public final class DurationParser {

    private static final Pattern PART = Pattern.compile("(\\d+)([smhdw])");
    private static final long MAX_SECONDS = Duration.ofDays(3650).getSeconds();

    private DurationParser() {}

    public static Duration parse(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Duration is required");
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        Matcher matcher = PART.matcher(normalized);
        int cursor = 0;
        long totalSeconds = 0;
        while (matcher.find()) {
            if (matcher.start() != cursor) {
                throw new IllegalArgumentException("Invalid duration: " + input);
            }
            long value;
            try {
                value = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid duration: " + input);
            }
            long multiplier = switch (matcher.group(2).charAt(0)) {
                case 's' -> 1L;
                case 'm' -> 60L;
                case 'h' -> 3600L;
                case 'd' -> 86400L;
                case 'w' -> 604800L;
                default -> throw new IllegalArgumentException("Invalid duration unit: " + input);
            };
            try {
                totalSeconds = Math.addExact(totalSeconds, Math.multiplyExact(value, multiplier));
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException("Duration is too large: " + input);
            }
            cursor = matcher.end();
        }
        if (cursor == 0 || cursor != normalized.length()) {
            throw new IllegalArgumentException("Invalid duration: " + input);
        }
        if (totalSeconds <= 0) {
            throw new IllegalArgumentException("Duration must be positive");
        }
        if (totalSeconds > MAX_SECONDS) {
            throw new IllegalArgumentException("Duration exceeds maximum of 3650 days");
        }
        return Duration.ofSeconds(totalSeconds);
    }

    public static Optional<Duration> parseOptional(String input) {
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(parse(input));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public static String format(Duration duration) {
        if (duration == null) {
            return "0s";
        }
        long total = Math.max(0L, duration.getSeconds());
        if (total == 0L) {
            return "0s";
        }
        long days = total / 86400L;
        total %= 86400L;
        long hours = total / 3600L;
        total %= 3600L;
        long minutes = total / 60L;
        long seconds = total % 60L;

        StringBuilder out = new StringBuilder();
        if (days > 0) {
            out.append(days).append('d');
        }
        if (hours > 0) {
            out.append(hours).append('h');
        }
        if (minutes > 0) {
            out.append(minutes).append('m');
        }
        if (seconds > 0) {
            out.append(seconds).append('s');
        }
        return out.toString();
    }
}
