package dev.melondev.meloncore.modules.defensive;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Pure Bukkit/Paper server-side line-of-sight evaluation using bounded ray sampling.
 * This inspects only server-known world geometry; it never claims to know or observe
 * a client's camera state.
 */
public final class LineOfSightGate {

    private static final double STEP = 0.25d;

    private LineOfSightGate() {}

    public static boolean hasSightToBlock(Player player, Block block, DefensiveSettings.Strictness strictness, double maxDistance) {
        if (player == null || block == null) {
            return true;
        }
        Location eye = safeEye(player);
        World world = block.getWorld();
        if (eye == null || world == null || eye.getWorld() == null) {
            return true;
        }
        if (!eye.getWorld().equals(world)) {
            return false;
        }
        Location center = new Location(world, block.getX() + 0.5d, block.getY() + 0.5d, block.getZ() + 0.5d);
        BlockKey excluded = new BlockKey(block.getX(), block.getY(), block.getZ());
        return evaluate(eye, center, strictness, maxDistance, excluded);
    }

    public static boolean hasSightToEntity(Player player, Entity target, DefensiveSettings.Strictness strictness, double maxDistance) {
        if (player == null || target == null) {
            return true;
        }
        Location eye = safeEye(player);
        Location base = target.getLocation();
        if (eye == null || base == null || eye.getWorld() == null || base.getWorld() == null) {
            return true;
        }
        if (!eye.getWorld().equals(base.getWorld())) {
            return false;
        }
        double height = Math.max(0.5d, target.getHeight());
        Location center = new Location(base.getWorld(), base.getX(), base.getY() + height * 0.5d, base.getZ());
        return evaluate(eye, center, strictness, maxDistance, null);
    }

    private static Location safeEye(Player player) {
        try {
            return player.getEyeLocation();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static boolean evaluate(Location eye, Location center, DefensiveSettings.Strictness strictness, double maxDistance, BlockKey excluded) {
        if (strictness == null) {
            strictness = DefensiveSettings.Strictness.NORMAL;
        }
        World world = eye.getWorld();
        if (world == null) {
            return true;
        }
        double dx = center.getX() - eye.getX();
        double dy = center.getY() - eye.getY();
        double dz = center.getZ() - eye.getZ();
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance < 0.05d) {
            return true;
        }
        double limit = Math.max(1.5d, Math.min(12.0d, maxDistance));
        if (distance > limit) {
            return false;
        }
        return switch (strictness) {
            case LENIENT -> countOccluders(world, eye.getX(), eye.getY(), eye.getZ(),
                    center.getX(), center.getY(), center.getZ(), distance, excluded, 2) <= 1;
            case NORMAL -> {
                if (countOccluders(world, eye.getX(), eye.getY(), eye.getZ(),
                        center.getX(), center.getY(), center.getZ(), distance, excluded, 1) == 0) {
                    yield true;
                }
                double[][] offsets = {
                        {0.35d, 0.0d, 0.0d}, {-0.35d, 0.0d, 0.0d},
                        {0.0d, 0.35d, 0.0d}, {0.0d, -0.35d, 0.0d},
                        {0.0d, 0.0d, 0.35d}, {0.0d, 0.0d, -0.35d}
                };
                for (double[] off : offsets) {
                    double tx = center.getX() + off[0];
                    double ty = center.getY() + off[1];
                    double tz = center.getZ() + off[2];
                    double odx = tx - eye.getX();
                    double ody = ty - eye.getY();
                    double odz = tz - eye.getZ();
                    double od = Math.sqrt(odx * odx + ody * ody + odz * odz);
                    if (od < 0.05d || countOccluders(world, eye.getX(), eye.getY(), eye.getZ(), tx, ty, tz, od, excluded, 1) == 0) {
                        yield true;
                    }
                }
                yield false;
            }
            case STRICT -> countOccluders(world, eye.getX(), eye.getY(), eye.getZ(),
                    center.getX(), center.getY(), center.getZ(), distance, excluded, 1) == 0;
        };
    }

    private static int countOccluders(
            World world,
            double sx, double sy, double sz,
            double ex, double ey, double ez,
            double distance,
            BlockKey excluded,
            int stopAt
    ) {
        double inv = 1.0d / distance;
        double ux = (ex - sx) * inv;
        double uy = (ey - sy) * inv;
        double uz = (ez - sz) * inv;
        int samples = (int) Math.ceil(distance / STEP);
        BlockKey eyeBlock = new BlockKey((int) Math.floor(sx), (int) Math.floor(sy), (int) Math.floor(sz));
        BlockKey previous = null;
        int distinctOccluders = 0;
        for (int i = 1; i <= samples; i++) {
            double traveled = Math.min(distance - 0.001d, i * STEP);
            if (traveled <= 0.0d) {
                continue;
            }
            int bx = (int) Math.floor(sx + ux * traveled);
            int by = (int) Math.floor(sy + uy * traveled);
            int bz = (int) Math.floor(sz + uz * traveled);
            BlockKey key = new BlockKey(bx, by, bz);
            if (key.equals(previous) || key.equals(excluded) || key.equals(eyeBlock)) {
                previous = key;
                continue;
            }
            previous = key;
            if (!OcclusionRules.isOccluding(world.getBlockAt(bx, by, bz).getType())) {
                continue;
            }
            distinctOccluders++;
            if (distinctOccluders >= stopAt) {
                return distinctOccluders;
            }
        }
        return distinctOccluders;
    }

    private record BlockKey(int x, int y, int z) {}
}
