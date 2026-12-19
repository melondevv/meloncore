package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Silent read-only container preview shown to vanished staff without opening the real container.
 */
public final class ContainerPreviewMenu extends MelonMenu {

    private final ItemStack[] items;

    public ContainerPreviewMenu(Component title, ItemStack[] sourceContents) {
        super(
                Math.max(1, Math.min(6, sourceContents == null ? 1 : (int) Math.ceil(sourceContents.length / 9.0))),
                title,
                ""
        );
        int slots = Math.min(size(), sourceContents == null ? 0 : sourceContents.length);
        this.items = new ItemStack[slots];
        for (int i = 0; i < slots; i++) {
            this.items[i] = InspectMenu.cloneOrNull(sourceContents[i]);
        }
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        ItemStack border = ItemBuilder.darkBorder().build();
        for (int i = 0; i < size(); i++) {
            if (i < items.length) {
                inventory.setItem(i, InspectMenu.cloneOrNull(items[i]));
            } else {
                inventory.setItem(i, border);
            }
        }
    }
}
