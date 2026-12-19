package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.List;
import java.util.Objects;

/**
 * Standardized 3-row confirmation dialog required for destructive operations
 * (deleting kits, warps, homes, altars, banning players, restoring backups).
 */
public final class ConfirmMenu extends MelonMenu {

    private final MessageService messages;
    private final String actionLabel;
    private final List<String> details;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public ConfirmMenu(
            MessageService messages,
            String requiredPermission,
            String actionLabel,
            List<String> details,
            Runnable onConfirm,
            Runnable onCancel
    ) {
        super(3, messages.parse("<#1B1F24>Confirm: <#FB7185>" + actionLabel), requiredPermission);
        this.messages = Objects.requireNonNull(messages, "messages");
        this.actionLabel = Objects.requireNonNull(actionLabel, "actionLabel");
        this.details = details == null ? List.of() : List.copyOf(details);
        this.onConfirm = Objects.requireNonNull(onConfirm, "onConfirm");
        this.onCancel = Objects.requireNonNull(onCancel, "onCancel");
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);

        setButton(11, ItemBuilder.of(Material.LIME_WOOL)
                .name(messages, "<#5CE65C><bold>CONFIRM")
                .loreLine(messages, "<#E5E7EB>" + actionLabel)
                .build(), requiredPermission(), event -> {
            playSuccessSound(viewer);
            onConfirm.run();
        });

        ItemBuilder info = ItemBuilder.of(Material.PAPER)
                .name(messages, "<#FBBF24>" + actionLabel);
        for (String line : details) {
            info.loreLine(messages, "<#9CA3AF>" + line);
        }
        setButton(13, info.build(), event -> {});

        setButton(15, ItemBuilder.of(Material.RED_WOOL)
                .name(messages, "<#FB7185><bold>CANCEL")
                .loreLine(messages, "<#9CA3AF>Abort without making changes")
                .build(), event -> {
            playClickSound(viewer);
            onCancel.run();
        });
    }
}
