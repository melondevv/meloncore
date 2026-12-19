package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import org.bukkit.entity.Player;

import java.util.Map;

/**
 * Shared defensive permission feedback used inside menu click handlers in addition to
 * the central {@code GuiEngine} click-time permission revalidation.
 */
final class DashboardFeedback {

    private DashboardFeedback() {
    }

    static boolean require(PermissionService permissions, MessageService messages, Player player, String node) {
        if (permissions.has(player, node)) {
            return true;
        }
        messages.send(player, "command.no-permission", Map.of("permission", node));
        MelonMenu.playErrorSound(player);
        return false;
    }

    static void runCommand(Player player, String command) {
        player.closeInventory();
        player.performCommand(command);
    }
}
