package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Controlled 6-row editor menu where rows 0–4 (slots 0–44) are editable item slots
 * and row 5 (slots 45–53) is a locked control bar with explicit Save / Cancel actions.
 */
public final class StorageMenu extends MelonMenu {

    private final MessageService messages;
    private final List<ItemStack> initialItems;
    private final Consumer<List<ItemStack>> onSave;
    private final Runnable onCancel;
    private boolean saved;

    public StorageMenu(
            Component title,
            String requiredPermission,
            MessageService messages,
            List<ItemStack> initialItems,
            Consumer<List<ItemStack>> onSave,
            Runnable onCancel
    ) {
        super(6, title, requiredPermission);
        this.messages = Objects.requireNonNull(messages, "messages");
        this.initialItems = initialItems == null ? List.of() : initialItems;
        this.onSave = Objects.requireNonNull(onSave, "onSave");
        this.onCancel = onCancel == null ? () -> {} : onCancel;
    }

    @Override
    public boolean isEditableSlot(int rawSlot) {
        return rawSlot >= 0 && rawSlot < 45;
    }

    /**
     * Template-safe mode (enabled by default for kit/recipe template editors) prevents extracting
     * pre-populated template items into the editor's personal inventory (eliminating item duplication).
     */
    public boolean isTemplateSafeMode() {
        return true;
    }

    public int firstEmptyEditableSlot(Inventory inventory) {
        for (int i = 0; i < 45; i++) {
            ItemStack item = inventory.getItem(i);
            if (item == null || item.getType().isAir()) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        for (int i = 0; i < Math.min(45, initialItems.size()); i++) {
            ItemStack item = initialItems.get(i);
            if (item != null && !item.getType().isAir()) {
                inventory.setItem(i, item.clone());
            }
        }
        ItemStack bar = ItemBuilder.darkBorder().build();
        for (int slot = 45; slot < 54; slot++) {
            inventory.setItem(slot, bar);
        }

        setButton(48, ItemBuilder.of(Material.LIME_CONCRETE)
                .name(messages, "<#5CE65C><bold>Save Changes")
                .loreLine(messages, "<#9CA3AF>Persist items immediately")
                .build(), requiredPermission(), event -> {
            List<ItemStack> snapshot = new ArrayList<>();
            for (int i = 0; i < 45; i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack != null && !stack.getType().isAir()) {
                    snapshot.add(stack.clone());
                }
            }
            saved = true;
            playSuccessSound(viewer);
            viewer.closeInventory();
            onSave.accept(snapshot);
        });

        setButton(50, ItemBuilder.of(Material.RED_CONCRETE)
                .name(messages, "<#FB7185><bold>Cancel")
                .loreLine(messages, "<#9CA3AF>Discard edits")
                .build(), event -> {
            playClickSound(viewer);
            viewer.closeInventory();
            onCancel.run();
        });
    }

    public boolean wasSaved() {
        return saved;
    }
}
