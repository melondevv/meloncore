package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable altar ritual definition loaded from {@code data/altars.yml}.
 */
public record AltarDefinition(
        String id,
        String worldName,
        double x,
        double y,
        double z,
        Material blockType,
        int durationSeconds,
        String particleColor,
        List<AltarIngredient> ingredients,
        Reward reward,
        boolean broadcast,
        String permission
) {

    public record Reward(Material material, String customItemId, int amount) {
        public Reward {
            if (amount <= 0) {
                throw new IllegalArgumentException("Reward amount must be positive");
            }
            if (MaterialChecks.isAirLike(material) && (customItemId == null || customItemId.isBlank())) {
                throw new IllegalArgumentException("Reward must define a material or custom-item id");
            }
        }

        public boolean isCustom() {
            return customItemId != null && !customItemId.isBlank();
        }
    }

    public AltarDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(worldName, "worldName");
        if (durationSeconds <= 0) {
            throw new IllegalArgumentException("Altar duration must be positive");
        }
        ingredients = ingredients == null ? List.of() : Collections.unmodifiableList(List.copyOf(ingredients));
        Objects.requireNonNull(reward, "reward");
        blockType = MaterialChecks.isAirLike(blockType) ? Material.ENCHANTING_TABLE : blockType;
        particleColor = particleColor == null || particleColor.isBlank() ? "#5CE65C" : particleColor;
        permission = permission == null ? "" : permission.trim();
    }

    public Location toLocation() {
        World world = Bukkit.getWorld(worldName);
        return world == null ? null : new Location(world, x, y, z);
    }

    public boolean matchesBlock(String world, int blockX, int blockY, int blockZ) {
        if (world == null || !worldName.equals(world)) {
            return false;
        }
        return (int) Math.floor(x) == blockX
                && (int) Math.floor(y) == blockY
                && (int) Math.floor(z) == blockZ;
    }

    public AltarDefinition withLocation(String newWorld, double newX, double newY, double newZ, Material newBlockType) {
        return new AltarDefinition(id, newWorld, newX, newY, newZ, newBlockType, durationSeconds,
                particleColor, ingredients, reward, broadcast, permission);
    }
}
