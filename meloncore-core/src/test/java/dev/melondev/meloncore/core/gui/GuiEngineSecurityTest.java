package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuiEngineSecurityTest {

    @Test
    void unauthorizedButtonClickIsCancelledAndHandlerNotExecuted() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        PermissionService permissions = new PermissionService();
        MessageService messages = mock(MessageService.class);
        ChatInputManager chatInput = new ChatInputManager(scheduler, messages);
        GuiEngine engine = new GuiEngine(scheduler, permissions, messages, chatInput);

        UUID viewerId = UUID.randomUUID();
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(viewerId);
        when(player.hasPermission("meloncore.menu.player")).thenReturn(true);
        when(player.hasPermission("meloncore.admin.dangerous")).thenReturn(false);

        AtomicBoolean executed = new AtomicBoolean(false);
        MelonMenu menu = new MelonMenu(3, Component.text("Test"), "meloncore.menu.player") {
            @Override
            protected void populate(Player viewer, Inventory inventory) {
                setButton(13, mock(ItemStack.class), "meloncore.admin.dangerous", e -> executed.set(true));
            }
        };

        Inventory top = mock(Inventory.class);
        when(top.getSize()).thenReturn(27);
        MelonMenuHolder holder = new MelonMenuHolder(viewerId, menu);
        holder.bindInventory(top);
        when(top.getHolder()).thenReturn(holder);
        menu.render(player, top);

        // Register active session via reflection-free path: test stale session first
        InventoryView view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(top);

        InventoryClickEvent click = mock(InventoryClickEvent.class);
        when(click.getView()).thenReturn(view);
        when(click.getWhoClicked()).thenReturn(player);
        when(click.getRawSlot()).thenReturn(13);
        when(click.getClick()).thenReturn(ClickType.LEFT);
        when(click.getAction()).thenReturn(InventoryAction.PICKUP_ALL);

        engine.onClick(click);
        verify(click).setCancelled(true);
        assertFalse(executed.get(), "Unauthorized or unverified session must never run button handler");
    }

    @Test
    void dragIntoNonEditableTopMenuIsCancelled() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        PermissionService permissions = new PermissionService();
        MessageService messages = mock(MessageService.class);
        ChatInputManager chatInput = new ChatInputManager(scheduler, messages);
        GuiEngine engine = new GuiEngine(scheduler, permissions, messages, chatInput);

        MelonMenu menu = new MelonMenu(3, Component.text("Locked"), "") {
            @Override protected void populate(Player viewer, Inventory inventory) {}
        };
        Inventory top = mock(Inventory.class);
        when(top.getSize()).thenReturn(27);
        MelonMenuHolder holder = new MelonMenuHolder(UUID.randomUUID(), menu);
        holder.bindInventory(top);
        when(top.getHolder()).thenReturn(holder);

        InventoryView view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(top);
        InventoryDragEvent drag = mock(InventoryDragEvent.class);
        when(drag.getView()).thenReturn(view);
        when(drag.getRawSlots()).thenReturn(Set.of(5, 30));

        engine.onDrag(drag);
        verify(drag).setCancelled(true);
    }
}
