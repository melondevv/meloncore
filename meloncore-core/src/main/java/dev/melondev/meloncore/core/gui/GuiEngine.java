package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central, Folia-safe GUI engine enforcing strict {@link MelonMenuHolder} session identity,
 * complete click/drag/shift/hotbar/drop anti-duplication guards, and live click-time
 * permission revalidation.
 */
public class GuiEngine implements Listener {

    private final PlatformScheduler scheduler;
    private final PermissionService permissions;
    private final MessageService messages;
    private final ChatInputManager chatInput;
    private final Map<UUID, UUID> activeSessions = new ConcurrentHashMap<>();

    public GuiEngine(
            PlatformScheduler scheduler,
            PermissionService permissions,
            MessageService messages,
            ChatInputManager chatInput
    ) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.chatInput = Objects.requireNonNull(chatInput, "chatInput");
    }

    public ChatInputManager chatInput() {
        return chatInput;
    }

    public void open(Player player, MelonMenu menu) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(menu, "menu");

        if (!menu.requiredPermission().isEmpty() && !permissions.has(player, menu.requiredPermission())) {
            messages.send(player, "command.no-permission", Map.of("permission", menu.requiredPermission()));
            MelonMenu.playErrorSound(player);
            return;
        }

        scheduler.runEntity(player, () -> openImmediate(player, menu));
    }

    public void openImmediate(Player player, MelonMenu menu) {
        if (!menu.requiredPermission().isEmpty() && !permissions.has(player, menu.requiredPermission())) {
            messages.send(player, "command.no-permission", Map.of("permission", menu.requiredPermission()));
            return;
        }
        MelonMenuHolder holder = new MelonMenuHolder(player.getUniqueId(), menu);
        Inventory inventory = Bukkit.createInventory(holder, menu.size(), menu.title());
        holder.bindInventory(inventory);
        menu.render(player, inventory);
        activeSessions.put(player.getUniqueId(), holder.sessionId());
        player.openInventory(inventory);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof MelonMenuHolder holder)) {
            return;
        }

        HumanEntity who = event.getWhoClicked();
        if (!(who instanceof Player player)) {
            event.setCancelled(true);
            return;
        }

        // Reject stale or mismatched viewer sessions
        UUID expectedSession = activeSessions.get(player.getUniqueId());
        if (!holder.viewerId().equals(player.getUniqueId())
                || expectedSession == null
                || !expectedSession.equals(holder.sessionId())) {
            event.setCancelled(true);
            scheduler.runEntity(player, player::closeInventory);
            return;
        }

        MelonMenu menu = holder.menu();

        // Live permission revalidation on every click
        if (!menu.requiredPermission().isEmpty() && !permissions.has(player, menu.requiredPermission())) {
            event.setCancelled(true);
            messages.send(player, "command.no-permission", Map.of("permission", menu.requiredPermission()));
            scheduler.runEntity(player, player::closeInventory);
            return;
        }

        int rawSlot = event.getRawSlot();
        int topSize = top.getSize();
        boolean clickedTop = rawSlot >= 0 && rawSlot < topSize;

        // Controlled StorageMenu editable slot path
        if (clickedTop && menu.isEditableSlot(rawSlot)) {
            if (menu instanceof StorageMenu storageMenu && storageMenu.isTemplateSafeMode()) {
                event.setCancelled(true);
                org.bukkit.inventory.ItemStack cursor = event.getCursor();
                if (cursor != null && !cursor.getType().isAir()) {
                    top.setItem(rawSlot, cursor.clone());
                } else {
                    top.setItem(rawSlot, null);
                }
            }
            return;
        }

        // Prevent sneaking items into/out of non-editable top inventory via shift-click, double-click, or hotbar swaps
        if (!clickedTop) {
            if (event.isShiftClick()
                    || event.getAction() == InventoryAction.COLLECT_TO_CURSOR
                    || event.getClick() == ClickType.DOUBLE_CLICK
                    || event.getClick() == ClickType.NUMBER_KEY
                    || event.getClick() == ClickType.SWAP_OFFHAND) {
                if (menu instanceof StorageMenu storageMenu && storageMenu.isTemplateSafeMode()) {
                    event.setCancelled(true);
                    if (event.isShiftClick()) {
                        org.bukkit.inventory.ItemStack current = event.getCurrentItem();
                        if (current != null && !current.getType().isAir()) {
                            int freeSlot = storageMenu.firstEmptyEditableSlot(top);
                            if (freeSlot >= 0) {
                                top.setItem(freeSlot, current.clone());
                            }
                        }
                    }
                } else if (!hasEditableSlots(menu, topSize)) {
                    event.setCancelled(true);
                } else if (event.isShiftClick()) {
                    // Ensure shift-click never spills into locked control-bar slots
                    int freeSlot = firstEmptyEditableSlot(menu, top, topSize);
                    if (freeSlot < 0) {
                        event.setCancelled(true);
                    }
                }
            }
            return;
        }

        // Top inventory non-editable slot: ALWAYS cancel to block item theft/duplication
        event.setCancelled(true);

        MelonMenu.Button button = menu.buttonAt(rawSlot);
        if (button == null || button.handler() == null) {
            return;
        }

        if (!button.requiredPermission().isEmpty() && !permissions.has(player, button.requiredPermission())) {
            messages.send(player, "command.no-permission", Map.of("permission", button.requiredPermission()));
            MelonMenu.playErrorSound(player);
            return;
        }

        button.handler().accept(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof MelonMenuHolder holder)) {
            return;
        }
        HumanEntity who = event.getWhoClicked();
        if (!(who instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        UUID expectedSession = activeSessions.get(player.getUniqueId());
        if (!holder.viewerId().equals(player.getUniqueId())
                || expectedSession == null
                || !expectedSession.equals(holder.sessionId())) {
            event.setCancelled(true);
            scheduler.runEntity(player, player::closeInventory);
            return;
        }
        MelonMenu menu = holder.menu();
        if (!menu.requiredPermission().isEmpty() && !permissions.has(player, menu.requiredPermission())) {
            event.setCancelled(true);
            scheduler.runEntity(player, player::closeInventory);
            return;
        }
        if (menu instanceof StorageMenu storageMenu && storageMenu.isTemplateSafeMode()) {
            event.setCancelled(true);
            return;
        }
        int topSize = top.getSize();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < topSize && !menu.isEditableSlot(rawSlot)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof MelonMenuHolder holder)) {
            return;
        }
        if (event.getPlayer() instanceof Player player) {
            activeSessions.remove(player.getUniqueId(), holder.sessionId());
            holder.menu().onClose(player, top);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        activeSessions.remove(event.getPlayer().getUniqueId());
    }

    public void closeAllOpenMenus() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            scheduler.runEntity(player, () -> {
                if (player.getOpenInventory().getTopInventory().getHolder() instanceof MelonMenuHolder) {
                    player.closeInventory();
                }
            });
        }
        activeSessions.clear();
        chatInput.clearAll();
    }

    private static boolean hasEditableSlots(MelonMenu menu, int size) {
        for (int i = 0; i < size; i++) {
            if (menu.isEditableSlot(i)) {
                return true;
            }
        }
        return false;
    }

    private static int firstEmptyEditableSlot(MelonMenu menu, Inventory top, int size) {
        for (int i = 0; i < size; i++) {
            if (menu.isEditableSlot(i)) {
                org.bukkit.inventory.ItemStack stack = top.getItem(i);
                if (stack == null || stack.getType().isAir()) {
                    return i;
                }
            }
        }
        return -1;
    }
}
