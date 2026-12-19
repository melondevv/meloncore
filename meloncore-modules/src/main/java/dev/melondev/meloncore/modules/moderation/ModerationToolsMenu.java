package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.gui.MelonMenuHolder;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Central staff tools hub providing quick access to vanish, staff chat, audit log,
 * and maintenance toggles with live per-click permission validation.
 */
public final class ModerationToolsMenu extends MelonMenu {

    private final MessageService messages;
    private final Consumer<Player> toggleVanish;
    private final Consumer<Player> toggleStaffChat;
    private final Consumer<Player> openAudit;
    private final Consumer<Player> toggleMaintenance;

    public ModerationToolsMenu(
            MessageService messages,
            Consumer<Player> toggleVanish,
            Consumer<Player> toggleStaffChat,
            Consumer<Player> openAudit,
            Consumer<Player> toggleMaintenance
    ) {
        super(3, messages.parse("<#1B1F24>Moderation Tools"), "meloncore.mod.tools");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.toggleVanish = Objects.requireNonNull(toggleVanish, "toggleVanish");
        this.toggleStaffChat = Objects.requireNonNull(toggleStaffChat, "toggleStaffChat");
        this.openAudit = Objects.requireNonNull(openAudit, "openAudit");
        this.toggleMaintenance = Objects.requireNonNull(toggleMaintenance, "toggleMaintenance");
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);

        bind(inventory, 10, Material.ENDER_EYE, "<#5CE65C>Toggle Vanish",
                "<#9CA3AF>Hide yourself from non-staff players",
                "meloncore.vanish.use", toggleVanish);

        bind(inventory, 11, Material.WRITTEN_BOOK, "<#5CE65C>Staff Chat",
                "<#9CA3AF>Toggle routing your chat to staff",
                "meloncore.staff.chat", toggleStaffChat);

        bind(inventory, 12, Material.PAPER, "<#5CE65C>Audit Log",
                "<#9CA3AF>View the latest 100 staff actions",
                "meloncore.audit.view", openAudit);

        bind(inventory, 14, Material.REDSTONE_TORCH, "<#5CE65C>Toggle Maintenance",
                "<#9CA3AF>Block non-bypass player logins",
                "meloncore.mod.maintenance", toggleMaintenance);
    }

    private void bind(
            Inventory inventory,
            int slot,
            Material material,
            String name,
            String lore,
            String permission,
            Consumer<Player> callback
    ) {
        setButton(slot, ItemBuilder.of(material)
                .name(messages, name)
                .loreLine(messages, lore)
                .build(), permission, (InventoryClickEvent event) -> {
            if (!(event.getWhoClicked() instanceof Player player)) {
                return;
            }
            playClickSound(player);
            callback.accept(player);
            Inventory top = event.getView().getTopInventory();
            if (top.getHolder() instanceof MelonMenuHolder holder
                    && holder.menu() == this) {
                render(player, top);
            }
        });
    }
}
