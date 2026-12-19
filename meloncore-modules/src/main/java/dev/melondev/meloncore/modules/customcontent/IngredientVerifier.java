package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure ingredient verification and atomic consumption helpers. All checks are completed
 * against a full inventory snapshot before any stack is touched.
 */
public final class IngredientVerifier {

    private IngredientVerifier() {}

    /**
     * Aggregates duplicate ingredient entries into a single material-to-required-amount map.
     */
    public static Map<Material, Integer> aggregate(List<AltarIngredient> ingredients) {
        Objects.requireNonNull(ingredients, "ingredients");
        Map<Material, Integer> totals = new LinkedHashMap<>();
        for (AltarIngredient ingredient : ingredients) {
            if (ingredient == null) {
                continue;
            }
            totals.merge(ingredient.material(), ingredient.amount(), IngredientVerifier::safeAdd);
        }
        return Collections.unmodifiableMap(totals);
    }

    /**
     * Counts usable items currently present in an inventory snapshot. Air and null entries are ignored.
     */
    public static Map<Material, Integer> countStacks(ItemStack[] contents) {
        Map<Material, Integer> counts = new LinkedHashMap<>();
        if (contents == null) {
            return counts;
        }
        for (ItemStack stack : contents) {
            if (stack == null || MaterialChecks.isAirLike(stack.getType()) || stack.getAmount() <= 0) {
                continue;
            }
            counts.merge(stack.getType(), stack.getAmount(), IngredientVerifier::safeAdd);
        }
        return counts;
    }

    public static boolean canFulfill(Map<Material, Integer> available, Map<Material, Integer> required) {
        return missing(available, required).isEmpty();
    }

    /**
     * Returns the exact shortage per required material. Empty when the inventory can pay in full.
     */
    public static Map<Material, Integer> missing(Map<Material, Integer> available, Map<Material, Integer> required) {
        Objects.requireNonNull(required, "required");
        Map<Material, Integer> missing = new LinkedHashMap<>();
        Map<Material, Integer> safeAvailable = available == null ? Map.of() : available;
        for (Map.Entry<Material, Integer> entry : required.entrySet()) {
            int need = entry.getValue() == null ? 0 : entry.getValue();
            if (need <= 0) {
                continue;
            }
            int have = safeAvailable.getOrDefault(entry.getKey(), 0);
            if (have < need) {
                missing.put(entry.getKey(), need - have);
            }
        }
        return missing;
    }

    /**
     * Consumes exactly the required quantities from a player's inventory. Callers MUST verify
     * {@link #canFulfill(Map, Map)} first; this method still refuses to touch anything if a
     * concurrent change left the inventory short, returning an empty map in that case.
     */
    public static Map<Material, Integer> consume(PlayerInventory inventory, Map<Material, Integer> required) {
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(required, "required");
        ItemStack[] contents = inventory.getContents();
        Map<Material, Integer> available = countStacks(contents);
        if (!canFulfill(available, required)) {
            return Map.of();
        }

        Map<Material, Integer> remaining = new LinkedHashMap<>();
        for (Map.Entry<Material, Integer> entry : required.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                remaining.put(entry.getKey(), entry.getValue());
            }
        }
        Map<Material, Integer> consumed = new LinkedHashMap<>();

        for (int slot = 0; slot < contents.length && !remaining.isEmpty(); slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || MaterialChecks.isAirLike(stack.getType()) || stack.getAmount() <= 0) {
                continue;
            }
            Integer need = remaining.get(stack.getType());
            if (need == null || need <= 0) {
                continue;
            }
            int take = Math.min(need, stack.getAmount());
            int leftOnStack = stack.getAmount() - take;
            if (leftOnStack <= 0) {
                inventory.setItem(slot, null);
            } else {
                stack.setAmount(leftOnStack);
                inventory.setItem(slot, stack);
            }
            consumed.merge(stack.getType(), take, IngredientVerifier::safeAdd);
            int stillNeeded = need - take;
            if (stillNeeded <= 0) {
                remaining.remove(stack.getType());
            } else {
                remaining.put(stack.getType(), stillNeeded);
            }
        }
        return consumed;
    }

    public static Map<Material, Integer> toMaterialMap(Material material, int amount) {
        Objects.requireNonNull(material, "material");
        if (amount <= 0) {
            return Map.of();
        }
        return Map.of(material, amount);
    }

    private static int safeAdd(int a, int b) {
        long sum = (long) a + (long) b;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(0L, sum);
    }
}
