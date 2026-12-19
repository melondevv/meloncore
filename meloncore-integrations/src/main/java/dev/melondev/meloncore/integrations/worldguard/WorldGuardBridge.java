package dev.melondev.meloncore.integrations.worldguard;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import org.bukkit.Location;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Optional WorldGuard region query implementation. Loaded only after MelonCore
 * confirms WorldGuard is installed and enabled; every query degrades to a safe
 * empty/false result if WorldGuard throws or is unavailable.
 */
public final class WorldGuardBridge implements WorldGuardRegionService {

    private final Logger logger;
    private volatile boolean warned;

    public WorldGuardBridge(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public boolean isInRegion(Location location, String regionName) {
        if (location == null || location.getWorld() == null || regionName == null || regionName.isBlank()) {
            return false;
        }
        String wanted = regionName.trim();
        try {
            for (ProtectedRegion region : applicableRegions(location)) {
                String id = region.getId();
                if (id != null && id.equalsIgnoreCase(wanted)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            logFailureOnce(t);
            return false;
        }
    }

    @Override
    public Set<String> regionsAt(Location location) {
        if (location == null || location.getWorld() == null) {
            return Set.of();
        }
        try {
            Set<String> ids = new LinkedHashSet<>();
            for (ProtectedRegion region : applicableRegions(location)) {
                String id = region.getId();
                if (id != null && !id.isBlank()) {
                    ids.add(id);
                }
            }
            return ids.isEmpty() ? Set.of() : Collections.unmodifiableSet(ids);
        } catch (Throwable t) {
            logFailureOnce(t);
            return Set.of();
        }
    }

    private Iterable<ProtectedRegion> applicableRegions(Location location) {
        RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();
        if (container == null) {
            return List.of();
        }
        RegionQuery query = container.createQuery();
        if (query == null) {
            return List.of();
        }
        ApplicableRegionSet result = query.getApplicableRegions(BukkitAdapter.adapt(location));
        return result == null ? List.of() : result;
    }

    private void logFailureOnce(Throwable t) {
        if (warned) {
            return;
        }
        warned = true;
        logger.warning("[MelonCore/Integrations] WorldGuard region query failed ("
                + t.getClass().getSimpleName() + "); region checks will degrade safely.");
    }
}
