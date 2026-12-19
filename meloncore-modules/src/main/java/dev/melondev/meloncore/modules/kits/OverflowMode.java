package dev.melondev.meloncore.modules.kits;

import java.util.Locale;
import java.util.Optional;

/**
 * Behavior when a kit claim does not fully fit in the player's inventory.
 */
public enum OverflowMode {

    /** Deliver whatever fits and drop remaining stacks at the player's feet. */
    DROP_AT_FEET,

    /** Reject the whole claim when all items cannot fit in the player's inventory. */
    REJECT_IF_FULL;

    public static Optional<OverflowMode> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        for (OverflowMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return Optional.of(mode);
            }
        }
        return Optional.empty();
    }
}
