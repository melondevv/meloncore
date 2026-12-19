package dev.melondev.meloncore.integrations.worldedit;

import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.Optional;

/**
 * Clean MelonCore-facing view of an optional WorldEdit selection lookup.
 * Registered in {@code ServiceRegistry} only when WorldEdit is present so
 * admin altar/world-border helpers can offer coordinate prefill without any
 * hard WorldEdit dependency.
 */
public interface WorldEditSelectionService {

    /**
     * Returns the player's current WorldEdit selection bounds, or empty when
     * WorldEdit is unavailable, no selection is defined, or lookup fails.
     */
    Optional<SelectionBounds> selection(Player player);

    default boolean hasSelection(Player player) {
        return selection(player).isPresent();
    }

    /**
     * Inclusive block-coordinate bounds of a WorldEdit selection.
     */
    record SelectionBounds(
            String worldName,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ
    ) {
        public SelectionBounds {
            Objects.requireNonNull(worldName, "worldName");
        }

        public int sizeX() {
            return Math.abs(maxX - minX) + 1;
        }

        public int sizeY() {
            return Math.abs(maxY - minY) + 1;
        }

        public int sizeZ() {
            return Math.abs(maxZ - minZ) + 1;
        }
    }
}
