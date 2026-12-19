package dev.melondev.meloncore.plugin.menu;

import java.util.Set;

/**
 * Deterministic slot reservation helper preventing configurable buttons from overwriting each other.
 */
final class MenuLayout {

    private static final int MAX_SLOTS = 54;

    private MenuLayout() {
    }

    static int reserve(Set<Integer> used, int configured, int fallback) {
        int chosen = isFree(used, configured) ? configured : fallback;
        if (!isFree(used, chosen)) {
            chosen = fallback;
            while (!isFree(used, chosen) && chosen < MAX_SLOTS) {
                chosen++;
            }
            if (!isFree(used, chosen)) {
                for (int slot = 0; slot < MAX_SLOTS; slot++) {
                    if (!used.contains(slot)) {
                        chosen = slot;
                        break;
                    }
                }
            }
        }
        if (chosen >= 0 && chosen < MAX_SLOTS) {
            used.add(chosen);
        }
        return chosen;
    }

    private static boolean isFree(Set<Integer> used, int slot) {
        return slot >= 0 && slot < MAX_SLOTS && !used.contains(slot);
    }
}
