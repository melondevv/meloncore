package dev.melondev.meloncore.modules.kits;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Ships two clean, editable default kits on first boot if {@code data/kits.yml} has none.
 */
final class DefaultKits {

    private DefaultKits() {}

    static List<KitDefinition> create() {
        List<KitDefinition> kits = new ArrayList<>(2);
        kits.add(new KitDefinition(
                "starter",
                "Starter Kit",
                "GRASS_BLOCK",
                3600L,
                false,
                starterItems()
        ));
        kits.add(new KitDefinition(
                "pvp-basic",
                "PvP Basic",
                "IRON_SWORD",
                7200L,
                false,
                pvpItems()
        ));
        return List.copyOf(kits);
    }

    private static List<ItemStack> starterItems() {
        List<ItemStack> items = new ArrayList<>();
        items.add(new ItemStack(Material.STONE_SWORD, 1));
        items.add(new ItemStack(Material.STONE_PICKAXE, 1));
        items.add(new ItemStack(Material.STONE_AXE, 1));
        items.add(new ItemStack(Material.OAK_LOG, 16));
        items.add(new ItemStack(Material.COOKED_BEEF, 16));
        items.add(new ItemStack(Material.TORCH, 16));
        return items;
    }

    private static List<ItemStack> pvpItems() {
        List<ItemStack> items = new ArrayList<>();
        items.add(new ItemStack(Material.IRON_SWORD, 1));
        items.add(new ItemStack(Material.IRON_CHESTPLATE, 1));
        items.add(new ItemStack(Material.IRON_LEGGINGS, 1));
        items.add(new ItemStack(Material.IRON_BOOTS, 1));
        items.add(new ItemStack(Material.SHIELD, 1));
        items.add(new ItemStack(Material.GOLDEN_APPLE, 2));
        items.add(new ItemStack(Material.ENDER_PEARL, 2));
        items.add(new ItemStack(Material.COOKED_BEEF, 8));
        return items;
    }
}
