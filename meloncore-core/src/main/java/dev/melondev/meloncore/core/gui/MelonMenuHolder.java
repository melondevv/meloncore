package dev.melondev.meloncore.core.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.UUID;

/**
 * Strict session-bound InventoryHolder identifying every MelonCore GUI.
 * Never relies on inventory title strings.
 */
public final class MelonMenuHolder implements InventoryHolder {

    private final UUID sessionId;
    private final UUID viewerId;
    private final MelonMenu menu;
    private Inventory inventory;

    public MelonMenuHolder(UUID viewerId, MelonMenu menu) {
        this.sessionId = UUID.randomUUID();
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
        this.menu = Objects.requireNonNull(menu, "menu");
    }

    void bindInventory(Inventory inventory) {
        this.inventory = Objects.requireNonNull(inventory, "inventory");
    }

    public UUID sessionId() {
        return sessionId;
    }

    public UUID viewerId() {
        return viewerId;
    }

    public MelonMenu menu() {
        return menu;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
