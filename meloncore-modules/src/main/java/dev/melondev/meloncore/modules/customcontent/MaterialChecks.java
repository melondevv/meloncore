package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Material;

/**
 * Registry-free material checks safe in pure domain logic and unit tests.
 */
final class MaterialChecks {

    private MaterialChecks() {}

    static boolean isAirLike(Material material) {
        return material == null
                || material == Material.AIR
                || material == Material.CAVE_AIR
                || material == Material.VOID_AIR;
    }
}
