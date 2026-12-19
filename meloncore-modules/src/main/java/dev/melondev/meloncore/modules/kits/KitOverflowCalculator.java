package dev.melondev.meloncore.modules.kits;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure inventory-fit simulator. Computes whether a list of incoming stacks can be placed
 * into a fixed number of inventory slots (merging with matching stacks first, then filling
 * empty slots) without touching any Bukkit inventory state.
 */
public final class KitOverflowCalculator {

    public record Stack(String key, int amount, int maxStackSize) {
        public Stack {
            Objects.requireNonNull(key, "key");
            if (amount < 0) {
                throw new IllegalArgumentException("amount must be >= 0");
            }
            maxStackSize = Math.max(1, Math.min(64, maxStackSize));
        }
    }

    public record Slot(String key, int amount, int maxStackSize) {
        public Slot {
            if (amount < 0) {
                throw new IllegalArgumentException("amount must be >= 0");
            }
            maxStackSize = Math.max(1, Math.min(64, maxStackSize));
        }
    }

    public record Result(boolean fitsAll, List<Stack> leftovers) {
        public Result {
            leftovers = leftovers == null ? List.of() : List.copyOf(leftovers);
        }
    }

    private KitOverflowCalculator() {}

    public static Result plan(List<Slot> existingSlots, int totalSlots, List<Stack> incoming) {
        Objects.requireNonNull(existingSlots, "existingSlots");
        Objects.requireNonNull(incoming, "incoming");

        int capacity = Math.max(totalSlots, existingSlots.size());
        if (capacity < 0) {
            capacity = 0;
        }

        String[] keys = new String[capacity];
        int[] amounts = new int[capacity];
        int[] maxes = new int[capacity];

        for (int i = 0; i < existingSlots.size() && i < capacity; i++) {
            Slot slot = existingSlots.get(i);
            if (slot == null) {
                continue;
            }
            int max = Math.max(1, Math.min(64, slot.maxStackSize()));
            maxes[i] = max;
            if (slot.key() != null && slot.amount() > 0) {
                keys[i] = slot.key();
                amounts[i] = Math.min(slot.amount(), max);
            }
        }

        List<Stack> leftovers = new ArrayList<>();
        for (Stack stack : incoming) {
            if (stack == null || stack.amount() <= 0) {
                continue;
            }
            String key = stack.key();
            int max = stack.maxStackSize();
            int remaining = stack.amount();

            for (int i = 0; i < capacity && remaining > 0; i++) {
                if (keys[i] != null && keys[i].equals(key) && amounts[i] > 0 && amounts[i] < maxes[i]) {
                    int move = Math.min(remaining, maxes[i] - amounts[i]);
                    amounts[i] += move;
                    remaining -= move;
                }
            }

            for (int i = 0; i < capacity && remaining > 0; i++) {
                if (keys[i] == null || amounts[i] <= 0) {
                    int move = Math.min(remaining, max);
                    keys[i] = key;
                    amounts[i] = move;
                    maxes[i] = max;
                    remaining -= move;
                }
            }

            if (remaining > 0) {
                leftovers.add(new Stack(key, remaining, max));
            }
        }

        return new Result(leftovers.isEmpty(), leftovers);
    }
}
