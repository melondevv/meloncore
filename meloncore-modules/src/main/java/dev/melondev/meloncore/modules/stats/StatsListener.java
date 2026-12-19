package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.AchievementRecord;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Objects;

/**
 * Bukkit event bridge for statistics tracking. All handlers stay in memory only;
 * persistence is handled by the module's batched flush timer or quit path.
 */
final class StatsListener implements Listener {

    private final StatsModule module;

    StatsListener(StatsModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        module.handleJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        module.handleQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        module.handleBlockBreak(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        module.handleBlockPlace(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        Entity dead = event.getEntity();
        Player killer = dead instanceof LivingEntity living ? living.getKiller() : null;
        if (dead instanceof Player victim) {
            if (killer != null && !killer.getUniqueId().equals(victim.getUniqueId())) {
                module.handlePlayerKill(killer);
            }
            module.handlePlayerDeath(victim);
            return;
        }
        if (killer != null && dead instanceof Mob) {
            module.handleMobKill(killer);
        }
    }
}
