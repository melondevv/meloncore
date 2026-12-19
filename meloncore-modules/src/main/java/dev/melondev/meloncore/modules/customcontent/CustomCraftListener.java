package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.inventory.CraftingRecipe;

import java.util.Objects;

/**
 * Enforces one-craft uniqueness across both player crafting and Crafter block automation.
 */
public class CustomCraftListener implements Listener {

    private final CustomContentModule module;

    public CustomCraftListener(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        if (!module.isEnabled() || module.recipeRegistry() == null || module.oneCraftStore() == null) {
            return;
        }
        String oneCraftId = module.recipeRegistry().oneCraftIdFor(event.getRecipe());
        if (oneCraftId == null) {
            return;
        }
        HumanEntity who = event.getWhoClicked();
        if (!(who instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        OneCraftStore store = module.oneCraftStore();
        if (store.isClaimed(oneCraftId)) {
            event.setCancelled(true);
            module.handleOneCraftDenied(player, oneCraftId);
            return;
        }
        if (event.isShiftClick()) {
            // Shift-click can multiply the result; force one-at-a-time crafting so only one exists.
            event.setCancelled(true);
            module.send(player, "<prefix><#FBBF24>One-craft items must be crafted one at a time (no shift-click).");
            return;
        }
        if (!store.claim(oneCraftId, player.getUniqueId(), player.getName())) {
            event.setCancelled(true);
            module.handleOneCraftDenied(player, oneCraftId);
            return;
        }
        module.announceOneCraftClaim(oneCraftId, player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrafterCraft(CrafterCraftEvent event) {
        if (!module.isEnabled() || module.recipeRegistry() == null || module.oneCraftStore() == null) {
            return;
        }
        CraftingRecipe recipe = event.getRecipe();
        String oneCraftId = module.recipeRegistry().oneCraftIdFor(recipe);
        if (oneCraftId == null) {
            return;
        }
        OneCraftStore store = module.oneCraftStore();
        if (store.isClaimed(oneCraftId)) {
            event.setCancelled(true);
            return;
        }
        if (!store.claim(oneCraftId, null, "Crafter")) {
            event.setCancelled(true);
            return;
        }
        module.announceOneCraftClaim(oneCraftId, null);
    }
}
