package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Objects;

/**
 * Routes right-clicks on configured altar blocks into the ritual validation/start pipeline.
 */
public class AltarListener implements Listener {

    private final CustomContentModule module;

    public AltarListener(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!module.isEnabled() || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.getHand() != null && event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || module.altarRegistry() == null) {
            return;
        }
        if (GoldenHeadManager.isGoldenHead(event.getItem())) {
            return;
        }
        AltarDefinition altar = module.altarRegistry().findAt(
                block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        if (altar == null) {
            return;
        }
        if (block.getType() != altar.blockType()) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        module.tryStartRitual(player, altar, block.getLocation());
    }
}
