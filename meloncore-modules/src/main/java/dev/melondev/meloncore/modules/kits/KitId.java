package dev.melondev.meloncore.modules.kits;

import java.util.Locale;
import java.util.Optional;

/**
 * Normalizes and validates kit identifiers so they are safe to use as YAML keys,
 * permission nodes, and command arguments.
 */
public final class KitId {

    public static final int MAX_LENGTH = 32;

    private KitId() {}

    /**
     * Sanitizes a raw kit identifier into lowercase {@code [a-z0-9-]} segments.
     * Returns {@link Optional#empty()} when no usable characters remain.
     */
    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(Math.min(trimmed.length(), MAX_LENGTH));
        boolean lastWasDash = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean alphanumeric = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            if (alphanumeric) {
                if (out.length() >= MAX_LENGTH) {
                    break;
                }
                out.append(c);
                lastWasDash = false;
            } else if (!lastWasDash && out.length() > 0 && out.length() < MAX_LENGTH) {
                out.append('-');
                lastWasDash = true;
            }
        }
        while (out.length() > 0 && out.charAt(out.length() - 1) == '-') {
            out.setLength(out.length() - 1);
        }
        return out.isEmpty() ? Optional.empty() : Optional.of(out.toString());
    }

    /**
     * Returns true only when the raw string is already in canonical normalized form.
     */
    public static boolean isValid(String raw) {
        if (raw == null) {
            return false;
        }
        Optional<String> normalized = normalize(raw);
        return normalized.isPresent() && normalized.get().equals(raw);
    }
}
