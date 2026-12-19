package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;

/**
 * Golden head PvP drops, right-click consumption, and per-player session cleanup on quit.
 */
public class GoldenHeadListener implements Listener {

    private final CustomContentModule module;

    public GoldenHeadListener(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!module.isEnabled() || module.goldenHeadManager() == null) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        if (!GoldenHeadManager.isGoldenHead(item)) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        GoldenHeadManager manager = module.goldenHeadManager();
        GoldenHeadManager.ConsumeResult result = manager.consume(player, event.getHand(), item);
        if (result == GoldenHeadManager.ConsumeResult.ON_COOLDOWN) {
            long remainingMs = manager.remainingCooldownMillis(player.getUniqueId());
            long seconds = Math.max(1L, (remainingMs + 999L) / 1000L);
            module.send(player, "<prefix><#FBBF24>Golden head is on cooldown for <#5CE65C>" + seconds + "s<#FBBF24>.");
        } else if (result == GoldenHeadManager.ConsumeResult.CONSUMED) {
            module.send(player, "<prefix><#5CE65C>Golden head consumed. <#9CA3AF>Regeneration, Absorption and Speed applied.");
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onDeath(PlayerDeathEvent event) {
        if (!module.isEnabled() || module.goldenHeadManager() == null) {
            return;
        }
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        GoldenHeadManager manager = module.goldenHeadManager();
        if (!manager.shouldDropOnKill(victim, killer)) {
            return;
        }
        event.getDrops().add(manager.createGoldenHead(1));
        if (killer != null) {
            module.send(killer, "<prefix><#FBBF24>You claimed a <#FDE047>Golden Head <#FBBF24>from <#E5E7EB>" + victim.getName() + "<#FBBF24>.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        if (module.goldenHeadManager() != null) {
            module.goldenHeadManager().clearCooldown(event.getPlayer().getUniqueId());
        }
        if (module.ritualManager() != null) {
            module.ritualManager().cancelForPlayer(event.getPlayer().getUniqueId(), "quit", true);
        }
    }
}
