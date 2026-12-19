package dev.melondev.meloncore.modules.teleport;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Folia-safe random teleport safety helpers. Predicates classify materials by name/set so they
 * are deterministic and unit-testable without a running server registry, while excluding every
 * hazardous or suffocating block: lava, water, magma, powder snow, cactus, fire, leaves, the void,
 * and solid blocks occupying the feet or head space.
 */
public final class RtpSafety {

    private static final Set<Material> AIR_LIKE = EnumSet.of(
            Material.AIR,
            Material.CAVE_AIR,
            Material.VOID_AIR
    );

    private static final Set<Material> UNSAFE_GROUND = EnumSet.of(
            Material.LAVA,
            Material.WATER,
            Material.MAGMA_BLOCK,
            Material.POWDER_SNOW,
            Material.CACTUS,
            Material.FIRE,
            Material.SOUL_FIRE,
            Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE,
            Material.SWEET_BERRY_BUSH,
            Material.WITHER_ROSE,
            Material.POINTED_DRIPSTONE,
            Material.BUBBLE_COLUMN
    );

    /**
     * Non-solid, non-colliding blocks that may occupy feet/head space without suffocating.
     * Anything not air-like and not listed here is treated as solid for headroom safety.
     */
    private static final Set<Material> PASSABLE = EnumSet.of(
            Material.SHORT_GRASS,
            Material.TALL_GRASS,
            Material.FERN,
            Material.LARGE_FERN,
            Material.DEAD_BUSH,
            Material.SEAGRASS,
            Material.TALL_SEAGRASS,
            Material.KELP,
            Material.KELP_PLANT,
            Material.SUGAR_CANE,
            Material.BAMBOO,
            Material.BAMBOO_SAPLING,
            Material.MANGROVE_PROPAGULE,
            Material.DANDELION,
            Material.POPPY,
            Material.BLUE_ORCHID,
            Material.ALLIUM,
            Material.AZURE_BLUET,
            Material.RED_TULIP,
            Material.ORANGE_TULIP,
            Material.WHITE_TULIP,
            Material.PINK_TULIP,
            Material.OXEYE_DAISY,
            Material.CORNFLOWER,
            Material.LILY_OF_THE_VALLEY,
            Material.TORCHFLOWER,
            Material.SUNFLOWER,
            Material.LILAC,
            Material.ROSE_BUSH,
            Material.PEONY,
            Material.PINK_PETALS,
            Material.PITCHER_PLANT,
            Material.BROWN_MUSHROOM,
            Material.RED_MUSHROOM,
            Material.CRIMSON_FUNGUS,
            Material.WARPED_FUNGUS,
            Material.CRIMSON_ROOTS,
            Material.WARPED_ROOTS,
            Material.NETHER_SPROUTS,
            Material.WEEPING_VINES,
            Material.TWISTING_VINES,
            Material.VINE,
            Material.LADDER,
            Material.GLOW_LICHEN,
            Material.HANGING_ROOTS,
            Material.SCULK_VEIN,
            Material.BIG_DRIPLEAF,
            Material.SMALL_DRIPLEAF,
            Material.FROGSPAWN,
            Material.TORCH,
            Material.WALL_TORCH,
            Material.SOUL_TORCH,
            Material.SOUL_WALL_TORCH,
            Material.REDSTONE_TORCH,
            Material.REDSTONE_WALL_TORCH,
            Material.REDSTONE_WIRE,
            Material.TRIPWIRE,
            Material.TRIPWIRE_HOOK,
            Material.STRING,
            Material.LEVER,
            Material.REPEATER,
            Material.COMPARATOR,
            Material.SNOW,
            Material.LIGHT,
            Material.STRUCTURE_VOID,
            Material.WHEAT,
            Material.CARROTS,
            Material.POTATOES,
            Material.BEETROOTS,
            Material.NETHER_WART,
            Material.COCOA,
            Material.PUMPKIN_STEM,
            Material.MELON_STEM,
            Material.ATTACHED_PUMPKIN_STEM,
            Material.ATTACHED_MELON_STEM
    );

    private RtpSafety() {
    }

    public record Candidate(int x, int z) {
    }

    public static boolean isSafeGround(Material material) {
        if (material == null || isAirLike(material) || isPassable(material)) {
            return false;
        }
        if (UNSAFE_GROUND.contains(material)) {
            return false;
        }
        return !material.name().endsWith("_LEAVES");
    }

    public static boolean isSafeBody(Material material) {
        if (material == null) {
            return false;
        }
        return isAirLike(material) || isPassable(material);
    }

    public static boolean isSafeSpot(Material ground, Material feet, Material head) {
        return isSafeGround(ground) && isSafeBody(feet) && isSafeBody(head);
    }

    public static Candidate pickCandidate(Random random, int centerX, int centerZ, int minRadius, int maxRadius) {
        Objects.requireNonNull(random, "random");
        int min = Math.max(0, Math.min(minRadius, maxRadius));
        int max = Math.max(min + 1, maxRadius);
        double angle = random.nextDouble() * Math.PI * 2.0;
        double radius = min + random.nextDouble() * (max - min);
        int x = centerX + (int) Math.round(Math.cos(angle) * radius);
        int z = centerZ + (int) Math.round(Math.sin(angle) * radius);
        return new Candidate(x, z);
    }

    /**
     * Finds the highest safe standing location at the given column. The caller MUST have the
     * chunk loaded on the owning region thread before invoking this method.
     */
    public static Optional<Location> findSafeLocation(World world, int x, int z) {
        Objects.requireNonNull(world, "world");
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return Optional.empty();
        }
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        int startY = Math.min(maxY - 3, world.getHighestBlockYAt(x, z));
        for (int y = startY; y >= minY + 1; y--) {
            Material ground = world.getBlockAt(x, y, z).getType();
            if (!isSafeGround(ground)) {
                continue;
            }
            Material feet = world.getBlockAt(x, y + 1, z).getType();
            Material head = world.getBlockAt(x, y + 2, z).getType();
            if (isSafeSpot(ground, feet, head)) {
                return Optional.of(new Location(world, x + 0.5, y + 1.0, z + 0.5, 0.0f, 0.0f));
            }
        }
        return Optional.empty();
    }

    private static boolean isAirLike(Material material) {
        return AIR_LIKE.contains(material);
    }

    private static boolean isPassable(Material material) {
        if (PASSABLE.contains(material)) {
            return true;
        }
        String name = material.name();
        return name.endsWith("_SAPLING")
                || name.endsWith("_BUTTON")
                || name.endsWith("_PRESSURE_PLATE")
                || name.endsWith("_SIGN")
                || name.endsWith("_BANNER")
                || name.endsWith("_CARPET")
                || name.endsWith("_CANDLE")
                || name.equals("CANDLE")
                || name.endsWith("_CORAL_FAN")
                || name.endsWith("_CORAL_WALL_FAN")
                || name.endsWith("_RAIL")
                || name.equals("RAIL");
    }
}
