package dev.melondev.meloncore.modules.restrictions;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Locale;

/**
 * AFK activity tracking, timeout verification support, AFK damage protection and quit cleanup.
 * Only block-level movement updates activity to avoid allocating locations on head turns.
 */
final class AfkListener implements Listener {

    private final RestrictionsModule module;

    AfkListener(RestrictionsModule module) {
        this.module = module;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        module.handlePlayerQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) {
            return;
        }
        module.recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) {
        module.recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String message = event.getMessage();
        if (message != null && message.toLowerCase(Locale.ROOT).startsWith("/afk")) {
            return;
        }
        module.recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        module.recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent event) {
        module.recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onConsume(PlayerItemConsumeEvent event) {
        module.recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        RestrictionsConfig cfg = module.config();
        Entity attacker = resolveAttacker(event.getDamager());
        if (attacker instanceof Player attackerPlayer && cfg.afk().enabled()) {
            module.recordActivity(attackerPlayer);
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        if (!cfg.afk().enabled() || !cfg.afk().protectionEnabled()) {
            return;
        }
        if (!module.isAfk(victim.getUniqueId()) || module.bypasses(victim)) {
            return;
        }
        if (attacker instanceof Player attackerPlayer) {
            if (module.bypasses(attackerPlayer)) {
                return;
            }
            if (cfg.afk().protectFromPlayers()) {
                event.setCancelled(true);
            }
        } else if (attacker instanceof LivingEntity) {
            if (cfg.afk().protectFromMobs()) {
                event.setCancelled(true);
            }
        }
    }

    private static Entity resolveAttacker(Entity damager) {
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            return shooter;
        }
        return damager;
    }
}
