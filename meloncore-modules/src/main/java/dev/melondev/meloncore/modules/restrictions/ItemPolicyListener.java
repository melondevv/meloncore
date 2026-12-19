package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.modules.restrictions.RestrictionsConfig.BanAction;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.view.AnvilView;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Event-driven enforcement for banned items, stack/count limits, enchantment bans/caps,
 * potion/tipped-arrow bans and brewing duration overrides.
 */
final class ItemPolicyListener implements Listener {

    private final RestrictionsModule module;

    ItemPolicyListener(RestrictionsModule module) {
        this.module = module;
    }

    private RestrictionsConfig config() {
        return module.config();
    }

    private RestrictionsEngine engine() {
        return module.engine();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        module.onPlayerJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        RestrictionsConfig cfg = config();
        if (!cfg.itemPolicy().enabled() && !cfg.enchantPolicy().enabled() && !cfg.potionPolicy().enabled()) {
            return;
        }
        Item itemEntity = event.getItem();
        ItemStack stack = itemEntity.getItemStack();
        if (stack == null) {
            return;
        }
        Material type = stack.getType();
        if (cfg.itemPolicy().enabled() && engine().isItemBanned(type) && !module.bypasses(player, type)) {
            event.setCancelled(true);
            module.handleBannedPickup(player, itemEntity, type);
            return;
        }
        if (module.bypasses(player, type)) {
            return;
        }
        if (cfg.potionPolicy().enabled() && engine().isPotionBanned(stack)) {
            event.setCancelled(true);
            module.sendMessage(player, "potion-blocked", Map.of("item", RestrictionsModule.prettyName(type)));
            return;
        }
        if (cfg.enchantPolicy().enabled() && engine().sanitizeItem(stack)) {
            itemEntity.setItemStack(stack);
        }
        if (cfg.itemPolicy().enabled()) {
            OptionalInt limit = engine().itemLimit(type);
            if (limit.isPresent()) {
                int current = module.countMaterial(player, type);
                if (current + stack.getAmount() > limit.getAsInt()) {
                    event.setCancelled(true);
                    module.sendMessage(player, "item-blocked", Map.of("item", RestrictionsModule.prettyName(type)));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null || item.getType().isAir()) {
            return;
        }
        RestrictionsConfig cfg = config();
        Material type = item.getType();
        if (cfg.itemPolicy().enabled() && engine().isItemBanned(type) && !module.bypasses(player, type)) {
            event.setCancelled(true);
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            module.discardBannedFromHand(player, event.getHand(), item);
            return;
        }
        if (module.bypasses(player, type)) {
            return;
        }
        if (cfg.potionPolicy().enabled() && engine().isPotionBanned(item)) {
            event.setCancelled(true);
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            module.sendMessage(player, "potion-blocked", Map.of("item", RestrictionsModule.prettyName(type)));
            return;
        }
        if (cfg.enchantPolicy().enabled() && module.sanitizeStack(item)) {
            EquipmentSlot hand = event.getHand();
            PlayerInventory inventory = player.getInventory();
            if (hand == EquipmentSlot.HAND) {
                inventory.setItemInMainHand(item);
            } else if (hand == EquipmentSlot.OFF_HAND) {
                inventory.setItemInOffHand(item);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null || item.getType().isAir()) {
            return;
        }
        RestrictionsConfig cfg = config();
        Material type = item.getType();
        if (cfg.itemPolicy().enabled() && engine().isItemBanned(type) && !module.bypasses(player, type)) {
            event.setCancelled(true);
            module.discardBannedFromHand(player, event.getHand(), item);
            return;
        }
        if (module.bypasses(player, type)) {
            return;
        }
        if (cfg.potionPolicy().enabled() && engine().isPotionBanned(item)) {
            event.setCancelled(true);
            module.sendMessage(player, "potion-blocked", Map.of("item", RestrictionsModule.prettyName(type)));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShootBow(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        ItemStack consumable = event.getConsumable();
        if (consumable == null || !config().potionPolicy().enabled()) {
            return;
        }
        if (module.bypasses(player, consumable.getType())) {
            return;
        }
        if (engine().isPotionBanned(consumable)) {
            event.setCancelled(true);
            module.sendMessage(player, "potion-blocked",
                    Map.of("item", RestrictionsModule.prettyName(consumable.getType())));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event) {
        handleSplash(event.getPotion().getItem(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLingeringSplash(LingeringPotionSplashEvent event) {
        if (config().potionPolicy().enabled() && engine().isPotionBanned(event.getEntity().getItem())) {
            event.setCancelled(true);
        }
    }

    private void handleSplash(ItemStack stack, PotionSplashEvent event) {
        if (!config().potionPolicy().enabled() || stack == null) {
            return;
        }
        if (!engine().isPotionBanned(stack)) {
            return;
        }
        if (event.getPotion().getShooter() instanceof Player player && module.bypasses(player, stack.getType())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        RestrictionsConfig cfg = config();
        if (!cfg.enchantPolicy().enabled()) {
            return;
        }
        Player player = event.getEnchanter();
        if (module.bypasses(player)) {
            return;
        }
        Map<Enchantment, Integer> additions = event.getEnchantsToAdd();
        boolean changed = false;
        if (additions != null && !additions.isEmpty()) {
            Iterator<Map.Entry<Enchantment, Integer>> iterator = additions.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<Enchantment, Integer> entry = iterator.next();
                Enchantment enchantment = entry.getKey();
                Integer level = entry.getValue();
                if (enchantment == null || level == null) {
                    continue;
                }
                if (engine().isEnchantmentBanned(enchantment)) {
                    iterator.remove();
                    changed = true;
                    continue;
                }
                OptionalInt cap = engine().enchantmentLimit(enchantment);
                if (cap.isPresent() && level > cap.getAsInt()) {
                    entry.setValue(cap.getAsInt());
                    changed = true;
                }
            }
            if (additions.isEmpty()) {
                event.setCancelled(true);
            }
        }
        ItemStack item = event.getItem();
        if (item != null && engine().sanitizeItem(item)) {
            event.setItem(item);
            changed = true;
        }
        if (changed) {
            module.sendMessage(player, "enchant-blocked", Map.of());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!config().enchantPolicy().enabled() && !config().itemPolicy().enabled() && !config().potionPolicy().enabled()) {
            return;
        }
        AnvilView view = event.getView();
        if (view != null && view.getPlayer() instanceof Player player && module.bypasses(player)) {
            return;
        }
        ItemStack result = event.getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }
        RestrictionsConfig cfg = config();
        if (cfg.itemPolicy().enabled() && engine().isItemBanned(result.getType())) {
            event.setResult(null);
            return;
        }
        if (cfg.potionPolicy().enabled() && engine().isPotionBanned(result)) {
            event.setResult(null);
            return;
        }
        boolean changed = false;
        if (cfg.enchantPolicy().enabled() && engine().sanitizeItem(result)) {
            changed = true;
        }
        if (cfg.itemPolicy().enabled()) {
            OptionalInt limit = engine().itemLimit(result.getType());
            if (limit.isPresent() && result.getAmount() > limit.getAsInt()) {
                result.setAmount(limit.getAsInt());
                changed = true;
            }
        }
        if (changed) {
            event.setResult(result);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (module.bypasses(player)) {
            return;
        }
        RestrictionsConfig cfg = config();
        if (!cfg.enchantPolicy().enabled() && !cfg.itemPolicy().enabled() && !cfg.potionPolicy().enabled()) {
            return;
        }
        ItemStack current = event.getCurrentItem();
        if (current != null && !current.getType().isAir()) {
            Material type = current.getType();
            if (cfg.itemPolicy().enabled() && engine().isItemBanned(type) && !module.bypasses(player, type)) {
                handleBannedCurrent(event, player, current, cfg.itemPolicy().banAction());
                return;
            }
            if (!module.bypasses(player, type) && cfg.potionPolicy().enabled() && engine().isPotionBanned(current)) {
                event.setCancelled(true);
                module.sendMessage(player, "potion-blocked",
                        Map.of("item", RestrictionsModule.prettyName(type)));
                return;
            }
            if (module.sanitizeStack(current)) {
                event.setCurrentItem(current);
            }
        }
        ItemStack cursor = event.getCursor();
        if (cursor != null && !cursor.getType().isAir()) {
            Material type = cursor.getType();
            if (cfg.itemPolicy().enabled() && engine().isItemBanned(type) && !module.bypasses(player, type)) {
                handleBannedCursor(event, player, cursor, cfg.itemPolicy().banAction());
                return;
            }
            if (!module.bypasses(player, type) && cfg.potionPolicy().enabled() && engine().isPotionBanned(cursor)) {
                event.setCancelled(true);
                event.getView().setCursor(new ItemStack(Material.AIR));
                module.sendMessage(player, "potion-blocked",
                        Map.of("item", RestrictionsModule.prettyName(type)));
                return;
            }
            if (module.sanitizeStack(cursor)) {
                event.getView().setCursor(cursor);
            }
        }
    }

    private void handleBannedCurrent(InventoryClickEvent event, Player player, ItemStack current, BanAction action) {
        boolean clickedPlayerInventory = event.getClickedInventory() instanceof PlayerInventory;
        if (clickedPlayerInventory && action == BanAction.BLOCK_ONLY) {
            return;
        }
        event.setCancelled(true);
        if (action == BanAction.BLOCK_ONLY) {
            module.sendMessage(player, "item-blocked",
                    Map.of("item", RestrictionsModule.prettyName(current.getType())));
            return;
        }
        event.setCurrentItem(new ItemStack(Material.AIR));
        if (action == BanAction.DROP) {
            try {
                player.getWorld().dropItemNaturally(player.getLocation(), current.clone());
            } catch (Throwable ignored) {
                // Best effort
            }
            module.sendMessage(player, "item-dropped",
                    Map.of("item", RestrictionsModule.prettyName(current.getType())));
        } else {
            module.sendMessage(player, "item-removed",
                    Map.of("item", RestrictionsModule.prettyName(current.getType())));
        }
    }

    private void handleBannedCursor(InventoryClickEvent event, Player player, ItemStack cursor, BanAction action) {
        if (action == BanAction.BLOCK_ONLY) {
            boolean clickedPlayerInventory = event.getClickedInventory() instanceof PlayerInventory;
            if (!clickedPlayerInventory) {
                event.setCancelled(true);
                module.sendMessage(player, "item-blocked",
                        Map.of("item", RestrictionsModule.prettyName(cursor.getType())));
            }
            return;
        }
        event.setCancelled(true);
        module.handleBannedCursor(player, cursor, stack -> event.getView().setCursor(stack));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        RestrictionsConfig cfg = config();
        if (!cfg.potionPolicy().enabled()) {
            return;
        }
        List<ItemStack> results = event.getResults();
        if (results == null || results.isEmpty()) {
            return;
        }
        for (ItemStack result : results) {
            if (result == null || result.getType() == Material.AIR) {
                continue;
            }
            if (engine().isPotionBanned(result)) {
                event.setCancelled(true);
                return;
            }
        }
        if (cfg.potionPolicy().durationOverridesSeconds().isEmpty()) {
            return;
        }
        for (int index = 0; index < results.size(); index++) {
            ItemStack original = results.get(index);
            if (original == null || original.getType() == Material.AIR) {
                continue;
            }
            ItemStack adjusted = module.applyBrewDurationOverrides(original);
            if (adjusted != original) {
                try {
                    results.set(index, adjusted);
                } catch (UnsupportedOperationException ignored) {
                    // Result list is immutable on this server build
                }
            }
        }
    }
}
