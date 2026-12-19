package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Material;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable recipe descriptor for both {@code data/recipes.yml} entries and the optional
 * toggleable classic SMP recipes shipped in the module configuration.
 */
public record CustomRecipeDefinition(
        String id,
        RecipeType type,
        Result result,
        List<String> shape,
        Map<Character, Material> shapedIngredients,
        List<Ingredient> shapelessIngredients,
        String oneCraftId,
        boolean builtin
) {

    public enum RecipeType { SHAPED, SHAPELESS }

    public record Ingredient(Material material, int amount) {
        public Ingredient {
            Objects.requireNonNull(material, "material");
            if (MaterialChecks.isAirLike(material)) {
                throw new IllegalArgumentException("Invalid ingredient material: " + material);
            }
            if (amount <= 0) {
                throw new IllegalArgumentException("Ingredient amount must be positive");
            }
        }
    }

    public record Result(Material material, String customItemId, int amount) {
        public Result {
            if (amount <= 0 || amount > 64) {
                throw new IllegalArgumentException("Recipe result amount must be between 1 and 64");
            }
            boolean hasCustom = customItemId != null && !customItemId.isBlank();
            if (!hasCustom && (MaterialChecks.isAirLike(material))) {
                throw new IllegalArgumentException("Recipe result must define a valid material or custom-item");
            }
        }

        public boolean isCustom() {
            return customItemId != null && !customItemId.isBlank();
        }
    }

    public CustomRecipeDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(result, "result");
        shape = shape == null ? List.of() : Collections.unmodifiableList(List.copyOf(shape));
        Map<Character, Material> shapedCopy = new LinkedHashMap<>();
        if (shapedIngredients != null) {
            shapedCopy.putAll(shapedIngredients);
        }
        shapedIngredients = Collections.unmodifiableMap(shapedCopy);
        shapelessIngredients = shapelessIngredients == null
                ? List.of()
                : Collections.unmodifiableList(List.copyOf(shapelessIngredients));
        oneCraftId = oneCraftId == null || oneCraftId.isBlank() ? null : oneCraftId;
    }

    public boolean isOneCraft() {
        return oneCraftId != null;
    }
}
