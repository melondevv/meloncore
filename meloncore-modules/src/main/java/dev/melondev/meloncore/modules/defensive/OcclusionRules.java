package dev.melondev.meloncore.modules.defensive;

import org.bukkit.Material;

/**
 * Conservative occlusion rules used by the server-side line-of-sight gate.
 * Only full solid covering blocks count as occluders; glass, slabs, stairs,
 * fences, gates, leaves, doors, trapdoors, panes, air, water and similar
 * non-covering blocks are intentionally ignored to prevent false positives.
 */
public final class OcclusionRules {

    private OcclusionRules() {}

    public static boolean isOccluding(Material material) {
        if (material == null || material.isAir()) {
            return false;
        }
        String name = material.name();
        if (name.equals("WATER") || name.equals("LAVA") || name.equals("BUBBLE_COLUMN")
                || name.equals("LIGHT") || name.equals("STRUCTURE_VOID") || name.equals("BARRIER")
                || name.equals("MOVING_PISTON")) {
            return false;
        }
        if (name.contains("GLASS") || name.contains("LEAVES") || name.contains("SLAB")
                || name.contains("FENCE") || name.contains("DOOR") || name.contains("GATE")
                || name.contains("PANE") || name.contains("STAIRS") || name.contains("WALL")
                || name.contains("CARPET") || name.contains("WATER") || name.contains("LAVA")
                || name.contains("ICE") || name.contains("VINE") || name.contains("PLANT")
                || name.contains("FLOWER") || name.contains("TORCH") || name.contains("SIGN")
                || name.contains("BANNER") || name.contains("BUTTON") || name.contains("PRESSURE_PLATE")
                || name.contains("RAIL") || name.contains("LADDER") || name.contains("LEVER")
                || name.contains("WEB") || name.contains("LILY") || name.contains("KELP")
                || name.contains("SEAGRASS") || name.contains("CORAL") || name.contains("CANDLE")
                || name.contains("CHAIN") || name.contains("LANTERN") || name.contains("SCAFFOLDING")
                || name.contains("BAMBOO")) {
            return false;
        }
        if (name.contains("SNOW") && !name.equals("SNOW_BLOCK")) {
            return false;
        }
        return material.isOccluding();
    }
}
