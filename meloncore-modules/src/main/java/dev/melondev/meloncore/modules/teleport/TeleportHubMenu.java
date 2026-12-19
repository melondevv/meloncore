package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

/**
 * Compact teleport hub with dark charcoal & melon-green chrome linking all teleport features.
 */
final class TeleportHubMenu extends MelonMenu {

    private final TeleportModule module;
    private final MessageService messages;

    TeleportHubMenu(TeleportModule module, MessageService messages) {
        super(3, messages.parse("<#1B1F24>Teleport Hub"), "");
        this.module = module;
        this.messages = messages;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);

        setButton(10, ItemBuilder.of(Material.RED_BED)
                .name(messages, "<#5CE65C><bold>Homes")
                .loreLine(messages, "<#9CA3AF>Manage and teleport to your personal homes")
                .build(), TeleportModule.PERM_HOME_USE, event -> {
            playClickSound(viewer);
            module.openHomes(viewer);
        });

        setButton(11, ItemBuilder.of(Material.ENDER_PEARL)
                .name(messages, "<#5CE65C><bold>Warps")
                .loreLine(messages, "<#9CA3AF>Browse and teleport to server warps")
                .build(), TeleportModule.PERM_WARP_USE, event -> {
            playClickSound(viewer);
            module.openWarps(viewer);
        });

        setButton(12, ItemBuilder.of(Material.BEACON)
                .name(messages, "<#5CE65C><bold>Spawn")
                .loreLine(messages, "<#9CA3AF>Teleport to the server spawn")
                .build(), TeleportModule.PERM_SPAWN, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
            module.teleportToSpawn(viewer);
        });

        setButton(13, ItemBuilder.of(Material.GRASS_BLOCK)
                .name(messages, "<#5CE65C><bold>Random Teleport")
                .loreLine(messages, "<#9CA3AF>Find a safe random location in this world")
                .build(), TeleportModule.PERM_RTP_USE, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
            module.startRtp(viewer);
        });

        setButton(14, ItemBuilder.of(Material.CLOCK)
                .name(messages, "<#5CE65C><bold>Back")
                .loreLine(messages, "<#9CA3AF>Return to your previous location")
                .build(), TeleportModule.PERM_BACK, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
            module.teleportBack(viewer);
        });

        boolean tpaDisabled = module.isTpaDisabled(viewer);
        setButton(15, ItemBuilder.of(tpaDisabled ? Material.BARRIER : Material.BELL)
                .name(messages, tpaDisabled
                        ? "<#FB7185><bold>TPA Requests: Disabled"
                        : "<#5CE65C><bold>TPA Requests: Enabled")
                .loreLine(messages, "<#9CA3AF>Click to toggle incoming teleport requests")
                .build(), TeleportModule.PERM_TPA_USE, event -> {
            playClickSound(viewer);
            module.toggleTpa(viewer);
            render(viewer, inventory);
        });

        setButton(16, closeButton(messages), event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }
}
