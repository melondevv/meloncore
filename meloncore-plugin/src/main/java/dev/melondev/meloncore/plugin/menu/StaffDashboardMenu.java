package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Staff moderation dashboard strictly separated from the player and admin surfaces.
 * Every action carries its own granular permission and is revalidated live on click.
 */
public final class StaffDashboardMenu extends MelonMenu {

    private static final String DEFAULT_TITLE = "<#1B1F24>Staff <#FB7185>Dashboard";
    private final DashboardNavigationFacade facade;

    public StaffDashboardMenu(DashboardNavigationFacade facade) {
        super(6, Objects.requireNonNull(facade, "facade").messages().parse(
                        facade.settings().title("menus.staff.title", DEFAULT_TITLE)),
                DashboardPermissions.STAFF_DASHBOARD);
        this.facade = facade;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        GuiSettings settings = facade.settings();
        MessageService messages = facade.messages();
        Set<Integer> used = new HashSet<>();

        int onlineCount = 0;
        try {
            onlineCount = Bukkit.getOnlinePlayers().size();
        } catch (Throwable ignored) {
            onlineCount = 0;
        }
        int playersSlot = MenuLayout.reserve(used,
                settings.slot("menus.staff.slots.players", 10), 10);
        setButton(playersSlot, ItemBuilder.of(
                        settings.icon("menus.staff.icons.players", Material.PLAYER_HEAD))
                .name(messages, "<#5CE65C>Online Players")
                .loreLine(messages, "<#E5E7EB>Select an online player to moderate")
                .loreLine(messages, "<#9CA3AF>Online now: <#E5E7EB>" + onlineCount)
                .loreLine(messages, "<#9CA3AF>Click to open selector")
                .build(), DashboardPermissions.STAFF_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new StaffOnlinePlayersMenu(facade));
        });

        ModerationService moderation = facade.services().find(ModerationService.class).orElse(null);
        boolean vanished = false;
        if (moderation != null) {
            try {
                vanished = moderation.isVanished(viewer.getUniqueId());
            } catch (Throwable ignored) {
                vanished = false;
            }
        }
        int vanishSlot = MenuLayout.reserve(used,
                settings.slot("menus.staff.slots.vanish", 12), 12);
        setButton(vanishSlot, ItemBuilder.of(settings.icon("menus.staff.icons.vanish", Material.GRAY_DYE))
                .name(messages, "<#5CE65C>Vanish Toggle")
                .loreLine(messages, "<#E5E7EB>Status: " + (vanished ? "<#5CE65C>Vanished" : "<#9CA3AF>Visible"))
                .loreLine(messages, "<#9CA3AF>Click to run <#34D399>/vanish")
                .glow(vanished)
                .build(), DashboardPermissions.VANISH, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer, DashboardPermissions.VANISH)) {
                return;
            }
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "vanish");
        });

        int staffChatSlot = MenuLayout.reserve(used,
                settings.slot("menus.staff.slots.staff-chat", 14), 14);
        setButton(staffChatSlot, ItemBuilder.of(
                        settings.icon("menus.staff.icons.staff-chat", Material.PAPER))
                .name(messages, "<#5CE65C>Staff Chat Toggle")
                .loreLine(messages, "<#E5E7EB>Toggle the staff chat channel")
                .loreLine(messages, "<#9CA3AF>Click to run <#34D399>/staffchat")
                .build(), DashboardPermissions.STAFF_CHAT, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer, DashboardPermissions.STAFF_CHAT)) {
                return;
            }
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "staffchat");
        });

        int auditSlot = MenuLayout.reserve(used,
                settings.slot("menus.staff.slots.audit-log", 16), 16);
        setButton(auditSlot, ItemBuilder.of(settings.icon("menus.staff.icons.audit-log", Material.BOOK))
                .name(messages, "<#5CE65C>Recent Audit Log")
                .loreLine(messages, "<#E5E7EB>Inspect the latest 100 staff audit entries")
                .loreLine(messages, "<#9CA3AF>Click to open audit viewer")
                .build(), DashboardPermissions.AUDIT_VIEW, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer, DashboardPermissions.AUDIT_VIEW)) {
                return;
            }
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new StaffAuditLogMenu(facade));
        });

        boolean alertsEnabled = facade.defensiveAlertsEnabled(viewer.getUniqueId());
        int alertsSlot = MenuLayout.reserve(used,
                settings.slot("menus.staff.slots.alerts", 22), 22);
        setButton(alertsSlot, ItemBuilder.of(settings.icon("menus.staff.icons.alerts", Material.BELL))
                .name(messages, "<#5CE65C>Defensive Alerts Toggle")
                .loreLine(messages, "<#E5E7EB>Status: "
                        + (alertsEnabled ? "<#5CE65C>Enabled" : "<#9CA3AF>Muted"))
                .loreLine(messages, "<#9CA3AF>Click to toggle defensive alert notifications")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/melon defensive alerts on|off")
                .glow(alertsEnabled)
                .build(), DashboardPermissions.DEFENSIVE_ADMIN, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                    DashboardPermissions.DEFENSIVE_ADMIN)) {
                return;
            }
            playClickSound(viewer);
            boolean enabledNow = facade.toggleDefensiveAlerts(viewer.getUniqueId());
            DashboardFeedback.runCommand(viewer, "melon defensive alerts " + (enabledNow ? "on" : "off"));
        });

        int closeSlot = MenuLayout.reserve(used,
                settings.slot("menus.staff.slots.close", 53), 53);
        setButton(closeSlot, ItemBuilder.of(settings.icon("menus.staff.icons.close", Material.BARRIER))
                .name(messages, "<#FB7185>Close")
                .loreLine(messages, "<#9CA3AF>Close this dashboard")
                .build(), DashboardPermissions.STAFF_DASHBOARD, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }
}
