package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Material;

import java.util.Objects;

/**
 * A single required ingredient stack for an altar ritual.
 */
public record AltarIngredient(Material material, int amount) {

    public AltarIngredient {
        Objects.requireNonNull(material, "material");
        if (MaterialChecks.isAirLike(material)) {
            throw new IllegalArgumentException("Altar ingredient material must not be air");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("Altar ingredient amount must be positive");
        }
    }
}
