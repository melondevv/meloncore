package dev.melondev.meloncore.integrations.worldguard;

import org.bukkit.Location;

import java.util.Set;

/**
 * Clean MelonCore-facing view of optional WorldGuard region queries. Keeps
 * WorldGuard classes out of caller signatures so modules can query regions
 * through {@code ServiceRegistry} without any hard dependency.
 */
public interface WorldGuardRegionService {

    /**
     * Returns whether the given location lies inside a region with the exact
     * (case-insensitive) id, including inherited/global regions reported by
     * WorldGuard's applicable-region query.
     */
    boolean isInRegion(Location location, String regionName);

    /**
     * Returns all applicable region ids at the given location, or an empty
     * immutable set when absent, invalid, or WorldGuard is unavailable.
     */
    Set<String> regionsAt(Location location);
}
