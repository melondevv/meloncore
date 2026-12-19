package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Base abstraction for all MelonCore menus with dark charcoal + melon-green chrome,
 * explicit slot-to-action maps, and per-click permission validation.
 */
public abstract class MelonMenu {

    public record Button(ItemStack icon, String requiredPermission, Consumer<InventoryClickEvent> handler) {}

    private final int rows;
    private final Component title;
    private final String requiredPermission;
    private final Map<Integer, Button> buttons = new HashMap<>();

    protected MelonMenu(int rows, Component title, String requiredPermission) {
        this.rows = Math.max(1, Math.min(6, rows));
        this.title = Objects.requireNonNull(title, "title");
        this.requiredPermission = requiredPermission == null ? "" : requiredPermission;
    }

    public int rows() { return rows; }
    public int size() { return rows * 9; }
    public Component title() { return title; }
    public String requiredPermission() { return requiredPermission; }

    /**
     * Override to return true only for controlled editor menus (e.g., {@link StorageMenu})
     * that permit moving items within an explicit range of slots.
     */
    public boolean isEditableSlot(int rawSlot) {
        return false;
    }

    public void setButton(int slot, ItemStack icon, String requiredPermission, Consumer<InventoryClickEvent> handler) {
        if (slot < 0 || slot >= size()) {
            return;
        }
        buttons.put(slot, new Button(icon, requiredPermission == null ? "" : requiredPermission, handler));
    }

    public void setButton(int slot, ItemStack icon, Consumer<InventoryClickEvent> handler) {
        setButton(slot, icon, "", handler);
    }

    public Button buttonAt(int slot) {
        return buttons.get(slot);
    }

    protected void clearButtons() {
        buttons.clear();
    }

    protected void fillFrame(Inventory inv) {
        ItemStack dark = ItemBuilder.darkBorder().build();
        ItemStack accent = ItemBuilder.accentBorder().build();
        int size = inv.getSize();
        for (int i = 0; i < size; i++) {
            int row = i / 9;
            int col = i % 9;
            boolean isEdge = row == 0 || row == (rows - 1) || col == 0 || col == 8;
            if (isEdge) {
                boolean isCorner = (row == 0 || row == rows - 1) && (col == 0 || col == 8);
                inv.setItem(i, isCorner ? accent : dark);
            }
        }
    }

    public final void render(Player viewer, Inventory inventory) {
        inventory.clear();
        clearButtons();
        populate(viewer, inventory);
        for (Map.Entry<Integer, Button> entry : buttons.entrySet()) {
            inventory.setItem(entry.getKey(), entry.getValue().icon());
        }
    }

    protected abstract void populate(Player viewer, Inventory inventory);

    public void onClose(Player viewer, Inventory inventory) {
        // Optional hook for storage/editor menus
    }

    public static void playClickSound(Player player) {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
    }

    public static void playErrorSound(Player player) {
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
    }

    public static void playSuccessSound(Player player) {
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
    }

    public static ItemStack backButton(MessageService messages) {
        return ItemBuilder.of(Material.ARROW)
                .name(messages, "<#5CE65C>« Back")
                .loreLine(messages, "<#9CA3AF>Return to previous menu")
                .build();
    }

    public static ItemStack closeButton(MessageService messages) {
        return ItemBuilder.of(Material.BARRIER)
                .name(messages, "<#FB7185>Close")
                .loreLine(messages, "<#9CA3AF>Close this menu")
                .build();
    }
}
