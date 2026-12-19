package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.List;

/**
 * Read-only preview of a kit's contents with a direct Claim button.
 */
public final class KitPreviewMenu extends MelonMenu {

    private static final int[] PREVIEW_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private final MessageService messages;
    private final GuiEngine guiEngine;
    private final KitsModule module;
    private final KitDefinition kit;

    public KitPreviewMenu(MessageService messages, GuiEngine guiEngine, KitsModule module, KitDefinition kit) {
        super(6, messages.parse("<#1B1F24>Kit Preview: <#5CE65C>" + kit.id()), "");
        this.messages = messages;
        this.guiEngine = guiEngine;
        this.module = module;
        this.kit = kit;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        List<ItemStack> items = kit.items();
        int shown = Math.min(items.size(), PREVIEW_SLOTS.length);
        for (int i = 0; i < shown; i++) {
            inventory.setItem(PREVIEW_SLOTS[i], items.get(i).clone());
        }

        ItemBuilder info = ItemBuilder.of(module.resolveIcon(kit.iconMaterial()))
                .name(messages, "<#5CE65C><bold>" + kit.displayName())
                .loreLine(messages, "<#9CA3AF>ID: <#E5E7EB>" + kit.id())
                .loreLine(messages, "<#9CA3AF>Items: <#E5E7EB>" + kit.itemCount());
        Duration cooldown = kit.cooldown();
        if (cooldown.isZero()) {
            info.loreLine(messages, "<#9CA3AF>Cooldown: <#5CE65C>None");
        } else {
            Duration remaining = module.remainingCooldown(viewer.getUniqueId(), kit.id());
            if (remaining.isZero()) {
                info.loreLine(messages, "<#9CA3AF>Cooldown: <#E5E7EB>" + KitsModule.formatDuration(cooldown));
            } else {
                info.loreLine(messages, "<#FBBF24>Cooldown: <#E5E7EB>"
                        + KitsModule.formatDuration(remaining) + " <#9CA3AF>remaining");
            }
        }
        if (kit.permissionRequired()) {
            info.loreLine(messages, "<#FBBF24>Permission: <#E5E7EB>" + kit.permissionNode());
        }
        setButton(4, info.build(), event -> {});

        if (items.size() > shown) {
            setButton(50, ItemBuilder.of(Material.PAPER)
                    .name(messages, "<#FBBF24>+" + (items.size() - shown) + " more item(s)")
                    .loreLine(messages, "<#9CA3AF>Use the kit editor to see every slot.")
                    .build(), event -> {});
        }

        setButton(45, backButton(messages), event -> {
            playClickSound(viewer);
            module.openKitsMenu(viewer);
        });

        ItemBuilder claimButton = ItemBuilder.of(Material.LIME_CONCRETE)
                .name(messages, "<#5CE65C><bold>Claim Kit")
                .loreLine(messages, "<#9CA3AF>Click to claim <#E5E7EB>" + kit.id());
        if (!cooldown.isZero()) {
            Duration remaining = module.remainingCooldown(viewer.getUniqueId(), kit.id());
            if (!remaining.isZero()) {
                claimButton.loreLine(messages, "<#FBBF24>Cooldown: <#E5E7EB>" + KitsModule.formatDuration(remaining));
            }
        }
        setButton(48, claimButton.build(), event -> {
            boolean claimed = module.claimKit(viewer, kit.id());
            if (claimed) {
                playSuccessSound(viewer);
            }
            module.openPreviewMenu(viewer, kit.id());
        });

        setButton(53, closeButton(messages), event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }
}
