package dev.melondev.meloncore.modules.restrictions;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.Objects;

/**
 * Drop and XP quality-of-life listener: safe item clumping, XP orb clumping,
 * custom-item drop glow and immortal tagged death drops.
 */
final class DropListener implements Listener {

    private final RestrictionsModule module;

    DropListener(RestrictionsModule module) {
        this.module = module;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        RestrictionsConfig.DropSettings drops = module.config().drops();
        if (!drops.glowCustomDrops() && !drops.itemClumpEnabled()) {
            return;
        }
        Item item = event.getEntity();
        if (drops.glowCustomDrops() && module.hasCustomItemTag(item.getItemStack())) {
            try {
                item.setGlowing(true);
            } catch (Throwable ignored) {
                // Cosmetic only
            }
        }
        if (drops.itemClumpEnabled()) {
            tryClumpItem(event, item, drops);
        }
    }

    private void tryClumpItem(ItemSpawnEvent event, Item item, RestrictionsConfig.DropSettings drops) {
        ItemStack stack = item.getItemStack();
        if (stack == null || stack.getType() == Material.AIR) {
            return;
        }
        int pickupDelay = item.getPickupDelay();
        if (pickupDelay < 0) {
            return;
        }
        if (!item.canPlayerPickup() && !item.canMobPickup()) {
            return;
        }
        Location location = item.getLocation();
        World world = location.getWorld();
        if (world == null || isHopperArea(world, location)) {
            return;
        }
        double radius = drops.itemClumpRadius();
        Collection<Entity> nearby;
        try {
            nearby = world.getNearbyEntities(location, radius, radius, radius);
        } catch (Throwable ignored) {
            return;
        }
        for (Entity entity : nearby) {
            if (!(entity instanceof Item other) || other == item || !other.isValid() || other.isDead()) {
                continue;
            }
            if (!org.bukkit.Bukkit.isOwnedByCurrentRegion(other)) {
                continue;
            }
            if (other.getPickupDelay() != pickupDelay) {
                continue;
            }
            if (!Objects.equals(other.getOwner(), item.getOwner())) {
                continue;
            }
            ItemStack otherStack = other.getItemStack();
            if (otherStack == null || !otherStack.isSimilar(stack)) {
                continue;
            }
            int maxStack = stack.getMaxStackSize();
            if (drops.itemClumpMaxStack() > 0) {
                maxStack = Math.min(drops.itemClumpMaxStack(), maxStack);
            }
            if (maxStack <= 1) {
                continue;
            }
            int space = maxStack - otherStack.getAmount();
            if (space <= 0) {
                continue;
            }
            int transfer = Math.min(space, stack.getAmount());
            if (transfer <= 0) {
                continue;
            }
            ItemStack merged = otherStack.clone();
            merged.setAmount(otherStack.getAmount() + transfer);
            other.setItemStack(merged);
            if (drops.glowCustomDrops() && module.hasCustomItemTag(stack)) {
                try {
                    other.setGlowing(true);
                } catch (Throwable ignored) {
                    // Cosmetic only
                }
            }
            int remaining = stack.getAmount() - transfer;
            if (remaining <= 0) {
                event.setCancelled(true);
            } else {
                ItemStack rest = stack.clone();
                rest.setAmount(remaining);
                item.setItemStack(rest);
            }
            return;
        }
    }

    private static boolean isHopperArea(World world, Location location) {
        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        if (world.getBlockAt(x, y, z).getType() == Material.HOPPER) {
            return true;
        }
        if (world.getBlockAt(x, y - 1, z).getType() == Material.HOPPER) {
            return true;
        }
        try {
            for (Entity entity : world.getNearbyEntities(location, 1.5, 1.5, 1.5)) {
                if (entity.getType() == EntityType.HOPPER_MINECART) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // Ignore entity lookup failures
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntitySpawn(EntitySpawnEvent event) {
        RestrictionsConfig.DropSettings drops = module.config().drops();
        if (!drops.xpClumpEnabled()) {
            return;
        }
        if (!(event.getEntity() instanceof ExperienceOrb orb)) {
            return;
        }
        Location location = orb.getLocation();
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        double radius = drops.xpClumpRadius();
        try {
            for (Entity entity : world.getNearbyEntities(location, radius, radius, radius)) {
                if (!(entity instanceof ExperienceOrb other) || other == orb
                        || !other.isValid() || other.isDead()
                        || !org.bukkit.Bukkit.isOwnedByCurrentRegion(other)) {
                    continue;
                }
                long combined = (long) other.getExperience() + orb.getExperience();
                other.setExperience((int) Math.min(Integer.MAX_VALUE, combined));
                event.setCancelled(true);
                return;
            }
        } catch (Throwable ignored) {
            // Leave the orb untouched if lookup fails
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onImmortalDropDamage(EntityDamageEvent event) {
        if (!module.config().drops().immortalDeathDrops()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!module.isImmortalDrop(entity)) {
            return;
        }
        event.setCancelled(true);
        if (entity instanceof Item item) {
            try {
                item.setFireTicks(0);
            } catch (Throwable ignored) {
                // Ignore
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onImmortalDropCombust(EntityCombustEvent event) {
        if (!module.config().drops().immortalDeathDrops()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!module.isImmortalDrop(entity)) {
            return;
        }
        event.setCancelled(true);
        if (entity instanceof Item item) {
            try {
                item.setFireTicks(0);
            } catch (Throwable ignored) {
                // Ignore
            }
        }
    }
}
