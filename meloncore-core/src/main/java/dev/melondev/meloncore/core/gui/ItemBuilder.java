package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Fluent Adventure-native item builder for dark charcoal & melon-green MelonCore menus.
 */
public final class ItemBuilder {

    private final ItemStack stack;
    private final ItemMeta meta;
    private final List<Component> lore = new ArrayList<>();

    private ItemBuilder(Material material, int amount) {
        this.stack = new ItemStack(Objects.requireNonNull(material, "material"), Math.max(1, amount));
        this.meta = this.stack.getItemMeta();
    }

    public static ItemBuilder of(Material material) {
        return new ItemBuilder(material, 1);
    }

    public static ItemBuilder of(Material material, int amount) {
        return new ItemBuilder(material, amount);
    }

    public static ItemBuilder filler() {
        return of(Material.GRAY_STAINED_GLASS_PANE).rawName(Component.empty());
    }

    public static ItemBuilder darkBorder() {
        return of(Material.BLACK_STAINED_GLASS_PANE).rawName(Component.empty());
    }

    public static ItemBuilder accentBorder() {
        return of(Material.LIME_STAINED_GLASS_PANE).rawName(Component.empty());
    }

    public ItemBuilder name(MessageService messages, String miniMessage) {
        if (meta != null) {
            meta.displayName(messages.parse(miniMessage));
        }
        return this;
    }

    public ItemBuilder rawName(Component component) {
        if (meta != null) {
            meta.displayName(component);
        }
        return this;
    }

    public ItemBuilder loreLine(MessageService messages, String miniMessage) {
        lore.add(messages.parse(miniMessage));
        return this;
    }

    public ItemBuilder loreLines(MessageService messages, List<String> lines) {
        for (String line : lines) {
            lore.add(messages.parse(line));
        }
        return this;
    }

    public ItemBuilder glow(boolean enabled) {
        if (enabled && meta != null) {
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
        return this;
    }

    public ItemBuilder hideAttributes() {
        if (meta != null) {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        }
        return this;
    }

    public ItemBuilder skullOwner(OfflinePlayer owner) {
        if (meta instanceof SkullMeta skullMeta && owner != null) {
            skullMeta.setOwningPlayer(owner);
        }
        return this;
    }

    public ItemStack build() {
        if (meta != null) {
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
