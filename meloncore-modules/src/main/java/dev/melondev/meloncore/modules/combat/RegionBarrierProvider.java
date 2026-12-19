package dev.melondev.meloncore.modules.combat;

import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Optional region-check hook registered by {@code meloncore-integrations} when WorldGuard is present.
 * MelonCore's combat module never imports WorldGuard directly; it only queries this predicate through
 * {@code ctx.services().find(RegionBarrierProvider.class)}.
 */
@FunctionalInterface
public interface RegionBarrierProvider {

    /**
     * @param player      player attempting the action while tagged
     * @param from        current location (may be null for non-teleport checks)
     * @param destination requested destination location (may be null)
     * @return true when a protected region forbids the action
     */
    boolean isBlocked(Player player, Location from, Location destination);
}
