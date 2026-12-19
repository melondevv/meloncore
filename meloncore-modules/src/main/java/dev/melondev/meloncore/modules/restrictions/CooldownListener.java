package dev.melondev.meloncore.modules.restrictions;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.entity.WindCharge;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Configurable material cooldowns backed by vanilla {@link Player#setCooldown(Material, int)}
 * with server-side validation on interact, consume, projectile launch and totem resurrection.
 */
final class CooldownListener implements Listener {

    private static final Set<Material> THROWABLE_PROJECTILES = EnumSet.of(
            Material.ENDER_PEARL,
            Material.WIND_CHARGE,
            Material.SNOWBALL,
            Material.EGG,
            Material.EXPERIENCE_BOTTLE,
            Material.SPLASH_POTION,
            Material.LINGERING_POTION
    );

    private static final Set<Material> CONSUMABLE_ITEMS = EnumSet.of(
            Material.GOLDEN_APPLE,
            Material.ENCHANTED_GOLDEN_APPLE,
            Material.POTION,
            Material.MILK_BUCKET,
            Material.HONEY_BOTTLE
    );

    private final RestrictionsModule module;

    CooldownListener(RestrictionsModule module) {
        this.module = module;
    }

    private boolean activeFor(Material material) {
        RestrictionsConfig.CooldownSettings settings = module.config().cooldowns();
        if (!settings.enabled()) {
            return false;
        }
        Long ticks = settings.ticks().get(material);
        return ticks != null && ticks > 0;
    }

    private int ticksFor(Material material) {
        Long ticks = module.config().cooldowns().ticks().get(material);
        if (ticks == null) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, ticks);
    }

    private boolean isConsumeTriggered(Material material) {
        if (THROWABLE_PROJECTILES.contains(material) || material == Material.TOTEM_OF_UNDYING) {
            return false;
        }
        if (CONSUMABLE_ITEMS.contains(material)) {
            return true;
        }
        try {
            return material.isEdible();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void notifyCooldown(Player player, Material material, int remainingTicks) {
        long seconds = Math.max(1L, (long) Math.ceil(remainingTicks / 20.0));
        module.sendMessage(player, "cooldown", Map.of(
                "seconds", String.valueOf(seconds),
                "item", RestrictionsModule.prettyName(material)
        ));
    }

    private static boolean isRightClick(PlayerInteractEvent event) {
        return event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK;
    }

    private static Material projectileMaterial(Projectile projectile) {
        if (projectile instanceof WindCharge) {
            return Material.WIND_CHARGE;
        }
        if (projectile instanceof ThrowableProjectile throwable) {
            ItemStack item = throwable.getItem();
            return item == null ? null : item.getType();
        }
        return null;
    }

    private static boolean hasTotem(Player player) {
        PlayerInventory inventory = player.getInventory();
        if (inventory == null) {
            return false;
        }
        ItemStack main = inventory.getItemInMainHand();
        ItemStack off = inventory.getItemInOffHand();
        return (main != null && main.getType() == Material.TOTEM_OF_UNDYING)
                || (off != null && off.getType() == Material.TOTEM_OF_UNDYING);
    }

    // ------------------------------------------------------------------
    // Interact
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractCheck(PlayerInteractEvent event) {
        if (!isRightClick(event)) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        Material material = item.getType();
        if (!activeFor(material)) {
            return;
        }
        Player player = event.getPlayer();
        if (module.bypasses(player, material)) {
            return;
        }
        int remaining = player.getCooldown(material);
        if (remaining > 0) {
            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
            notifyCooldown(player, material, remaining);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteractApply(PlayerInteractEvent event) {
        if (!isRightClick(event) || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        Material material = item.getType();
        if (!activeFor(material) || isConsumeTriggered(material)
                || material == Material.TOTEM_OF_UNDYING
                || THROWABLE_PROJECTILES.contains(material)) {
            return;
        }
        Player player = event.getPlayer();
        if (module.bypasses(player, material)) {
            return;
        }
        if (player.getCooldown(material) <= 0) {
            player.setCooldown(material, ticksFor(material));
        }
    }

    // ------------------------------------------------------------------
    // Consume
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsumeCheck(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        Material material = item.getType();
        if (!activeFor(material) || !isConsumeTriggered(material)) {
            return;
        }
        Player player = event.getPlayer();
        if (module.bypasses(player, material)) {
            return;
        }
        int remaining = player.getCooldown(material);
        if (remaining > 0) {
            event.setCancelled(true);
            notifyCooldown(player, material, remaining);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsumeApply(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        Material material = item.getType();
        if (!activeFor(material) || !isConsumeTriggered(material)) {
            return;
        }
        Player player = event.getPlayer();
        if (module.bypasses(player, material)) {
            return;
        }
        if (player.getCooldown(material) <= 0) {
            player.setCooldown(material, ticksFor(material));
        }
    }

    // ------------------------------------------------------------------
    // Projectile launch
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onProjectileLaunchCheck(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) {
            return;
        }
        Material material = projectileMaterial(event.getEntity());
        if (material == null || !activeFor(material)) {
            return;
        }
        if (module.bypasses(player, material)) {
            return;
        }
        int remaining = player.getCooldown(material);
        if (remaining > 0) {
            event.setCancelled(true);
            notifyCooldown(player, material, remaining);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileLaunchApply(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) {
            return;
        }
        Material material = projectileMaterial(event.getEntity());
        if (material == null || !activeFor(material)) {
            return;
        }
        if (module.bypasses(player, material)) {
            return;
        }
        if (player.getCooldown(material) <= 0) {
            player.setCooldown(material, ticksFor(material));
        }
    }

    // ------------------------------------------------------------------
    // Totem resurrection
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onResurrectCheck(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!activeFor(Material.TOTEM_OF_UNDYING) || !hasTotem(player)) {
            return;
        }
        if (module.bypasses(player, Material.TOTEM_OF_UNDYING)) {
            return;
        }
        int remaining = player.getCooldown(Material.TOTEM_OF_UNDYING);
        if (remaining > 0) {
            event.setCancelled(true);
            notifyCooldown(player, Material.TOTEM_OF_UNDYING, remaining);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrectApply(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!activeFor(Material.TOTEM_OF_UNDYING) || !hasTotem(player)) {
            return;
        }
        if (module.bypasses(player, Material.TOTEM_OF_UNDYING)) {
            return;
        }
        if (player.getCooldown(Material.TOTEM_OF_UNDYING) <= 0) {
            player.setCooldown(Material.TOTEM_OF_UNDYING, ticksFor(Material.TOTEM_OF_UNDYING));
        }
    }
}
