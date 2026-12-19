package dev.melondev.meloncore.integrations.worldedit;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.NullRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.World;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Optional WorldEdit selection helper. Loaded only after MelonCore confirms
 * WorldEdit is installed and enabled; degrades to {@link Optional#empty()} on
 * absent selections, invalid players, or version mismatches.
 */
public final class WorldEditBridge implements WorldEditSelectionService {

    private final Logger logger;
    private volatile boolean warned;

    public WorldEditBridge(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public Optional<SelectionBounds> selection(Player player) {
        if (player == null) {
            return Optional.empty();
        }
        try {
            org.bukkit.World bukkitWorld = player.getWorld();
            if (bukkitWorld == null) {
                return Optional.empty();
            }
            WorldEdit worldEdit = WorldEdit.getInstance();
            if (worldEdit == null || worldEdit.getSessionManager() == null) {
                return Optional.empty();
            }
            LocalSession session = worldEdit.getSessionManager().findByName(player.getName());
            if (session == null) {
                return Optional.empty();
            }
            World editWorld = BukkitAdapter.adapt(bukkitWorld);
            if (editWorld == null || !session.isSelectionDefined(editWorld)) {
                return Optional.empty();
            }
            Region region = session.getSelection(editWorld);
            if (region == null || region instanceof NullRegion) {
                return Optional.empty();
            }
            BlockVector3 min = region.getMinimumPoint();
            BlockVector3 max = region.getMaximumPoint();
            if (min == null || max == null) {
                return Optional.empty();
            }
            return Optional.of(new SelectionBounds(
                    bukkitWorld.getName(),
                    min.getBlockX(), min.getBlockY(), min.getBlockZ(),
                    max.getBlockX(), max.getBlockY(), max.getBlockZ()
            ));
        } catch (Throwable t) {
            logFailureOnce(t);
            return Optional.empty();
        }
    }

    private void logFailureOnce(Throwable t) {
        if (warned) {
            return;
        }
        warned = true;
        logger.warning("[MelonCore/Integrations] WorldEdit selection lookup failed ("
                + t.getClass().getSimpleName() + "); selection prefill will degrade gracefully.");
    }
}
