package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Session-bound inventory / ender chest inspection menu.
 * <p>
 * Editable slots are revalidated on every click against live {@code .edit} permission,
 * viewer presence, target presence, and online status. Offline snapshot menus are
 * permanently locked read-only.
 */
public final class InspectMenu extends MelonMenu {

    @FunctionalInterface
    public interface SyncHandler {
        void sync(InspectMenu menu, Inventory inventory);
    }

    private final PermissionService permissions;
    private final UUID viewerId;
    private final UUID targetId;
    private final String targetName;
    private final boolean ender;
    private final boolean online;
    private final String editPermission;
    private final SyncHandler syncHandler;
    private ItemStack[] snapshot;

    public InspectMenu(
            MessageService messages,
            PermissionService permissions,
            String requiredPermission,
            String editPermission,
            UUID viewerId,
            UUID targetId,
            String targetName,
            boolean ender,
            boolean online,
            ItemStack[] initialItems,
            SyncHandler syncHandler
    ) {
        super(
                ender ? 4 : 5,
                messages.parse(
                        "<#1B1F24>" + (ender ? "Ender Chest: " : "Inventory: ") + "<#5CE65C><player>"
                                + (online ? "" : " <#9CA3AF>(Read-Only Snapshot)"),
                        Map.of("player", targetName == null ? "?" : targetName)
                ),
                requiredPermission
        );
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
        this.targetId = Objects.requireNonNull(targetId, "targetId");
        this.targetName = targetName == null ? "?" : targetName;
        this.ender = ender;
        this.online = online;
        this.editPermission = Objects.requireNonNull(editPermission, "editPermission");
        this.syncHandler = syncHandler;
        int limit = itemSlots();
        this.snapshot = new ItemStack[limit];
        if (initialItems != null) {
            for (int i = 0; i < limit && i < initialItems.length; i++) {
                this.snapshot[i] = cloneOrNull(initialItems[i]);
            }
        }
    }

    public UUID viewerId() {
        return viewerId;
    }

    public UUID targetId() {
        return targetId;
    }

    public String targetName() {
        return targetName;
    }

    public boolean ender() {
        return ender;
    }

    public boolean online() {
        return online;
    }

    public String editPermission() {
        return editPermission;
    }

    public int itemSlots() {
        return ender ? 27 : 41;
    }

    @Override
    public boolean isEditableSlot(int rawSlot) {
        if (!online) {
            return false;
        }
        if (rawSlot < 0 || rawSlot >= itemSlots()) {
            return false;
        }
        Player viewer = Bukkit.getPlayer(viewerId);
        if (viewer == null || !viewer.isOnline()) {
            return false;
        }
        Player target = Bukkit.getPlayer(targetId);
        if (target == null || !target.isOnline()) {
            return false;
        }
        return permissions.has(viewer, editPermission);
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        int limit = itemSlots();
        ItemStack border = ItemBuilder.darkBorder().build();
        for (int i = 0; i < size(); i++) {
            if (i < limit) {
                inventory.setItem(i, cloneOrNull(snapshot[i]));
            } else {
                inventory.setItem(i, border);
            }
        }
    }

    @Override
    public void onClose(Player viewer, Inventory inventory) {
        if (online && syncHandler != null && inventory != null) {
            syncHandler.sync(this, inventory);
        }
    }

    public ItemStack[] copySnapshot() {
        ItemStack[] copy = new ItemStack[itemSlots()];
        for (int i = 0; i < copy.length; i++) {
            copy[i] = cloneOrNull(snapshot[i]);
        }
        return copy;
    }

    public void updateSnapshot(ItemStack[] items) {
        ItemStack[] next = new ItemStack[itemSlots()];
        if (items != null) {
            for (int i = 0; i < next.length && i < items.length; i++) {
                next[i] = cloneOrNull(items[i]);
            }
        }
        this.snapshot = next;
    }

    public static ItemStack cloneOrNull(ItemStack stack) {
        return stack == null || stack.getType().isAir() ? null : stack.clone();
    }
}
