package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.core.gui.ConfirmMenu;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Per-player moderation actions menu. Every click revalidates its own granular permission
 * server-side; permanent bans are routed through the standardized {@link ConfirmMenu}.
 */
public final class PlayerModerationActionsMenu extends MelonMenu {

    private static final String DEFAULT_TITLE = "<#1B1F24>Moderate: <#FB7185>%player%";

    private final DashboardNavigationFacade facade;
    private final UUID targetId;
    private final String targetName;

    public PlayerModerationActionsMenu(
            DashboardNavigationFacade facade,
            UUID targetId,
            String targetName
    ) {
        super(6, renderTitle(Objects.requireNonNull(facade, "facade"), targetName),
                DashboardPermissions.STAFF_DASHBOARD);
        this.facade = facade;
        this.targetId = Objects.requireNonNull(targetId, "targetId");
        this.targetName = targetName == null ? "" : targetName;
    }

    private static Component renderTitle(DashboardNavigationFacade facade, String targetName) {
        String template = facade.settings().title("menus.moderation.title", DEFAULT_TITLE);
        String safeName = DashboardText.escape(
                targetName == null || targetName.isBlank() ? "Unknown" : targetName);
        return facade.messages().parse(template.replace("%player%", safeName));
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        GuiSettings settings = facade.settings();
        MessageService messages = facade.messages();
        Set<Integer> used = new HashSet<>();

        placeAction(used, settings, messages, viewer, "vanish", 10,
                "Toggle Vanish", Material.GRAY_DYE,
                List.of("<#9CA3AF>Toggle your own vanish state", "<#9CA3AF>Command: <#34D399>/vanish"),
                DashboardPermissions.VANISH,
                event -> toggleVanish(viewer));

        placeAction(used, settings, messages, viewer, "invsee", 11,
                "Live InvSee", Material.CHEST,
                List.of("<#9CA3AF>Inspect the target's live inventory", "<#9CA3AF>Command: <#34D399>/invsee " + safeTargetForLore()),
                DashboardPermissions.INVSEE,
                event -> runModeration(viewer, DashboardPermissions.INVSEE, "invsee", true));

        placeAction(used, settings, messages, viewer, "endersee", 12,
                "EnderSee", Material.ENDER_CHEST,
                List.of("<#9CA3AF>Inspect the target's ender chest", "<#9CA3AF>Command: <#34D399>/endersee " + safeTargetForLore()),
                DashboardPermissions.ENDERSEE,
                event -> runModeration(viewer, DashboardPermissions.ENDERSEE, "endersee", true));

        placeAction(used, settings, messages, viewer, "freeze", 13,
                "Freeze", Material.PACKED_ICE,
                List.of("<#9CA3AF>Prevent the target from moving", "<#9CA3AF>Command: <#34D399>/freeze " + safeTargetForLore()),
                DashboardPermissions.MOD_FREEZE,
                event -> runModeration(viewer, DashboardPermissions.MOD_FREEZE, "freeze", true));

        placeAction(used, settings, messages, viewer, "kick", 14,
                "Kick", Material.IRON_BOOTS,
                List.of("<#9CA3AF>Disconnect the target from the server", "<#9CA3AF>Command: <#34D399>/kick " + safeTargetForLore()),
                DashboardPermissions.MOD_KICK,
                event -> runModeration(viewer, DashboardPermissions.MOD_KICK, "kick", true));

        placeAction(used, settings, messages, viewer, "mute", 15,
                "Mute", Material.BELL,
                List.of("<#9CA3AF>Silence the target in chat", "<#9CA3AF>Command: <#34D399>/mute " + safeTargetForLore()),
                DashboardPermissions.MOD_MUTE,
                event -> runModeration(viewer, DashboardPermissions.MOD_MUTE, "mute", false));

        placeAction(used, settings, messages, viewer, "warn", 16,
                "Warn", Material.PAPER,
                List.of("<#9CA3AF>Issue an official warning", "<#9CA3AF>Command: <#34D399>/warn " + safeTargetForLore() + " <reason>"),
                DashboardPermissions.MOD_WARN,
                event -> openWarnPrompt(viewer));

        placeAction(used, settings, messages, viewer, "history", 21,
                "Punishment History", Material.WRITABLE_BOOK,
                List.of("<#9CA3AF>Review this player's punishment history", "<#9CA3AF>Command: <#34D399>/history " + safeTargetForLore()),
                DashboardPermissions.MOD_HISTORY,
                event -> runModeration(viewer, DashboardPermissions.MOD_HISTORY, "history", false));

        placeAction(used, settings, messages, viewer, "ban", 23,
                "Ban Player", Material.BARRIER,
                List.of("<#FB7185>Permanent ban (confirmation required)", "<#9CA3AF>Command: <#34D399>/ban " + safeTargetForLore()),
                DashboardPermissions.MOD_BAN,
                event -> openBanConfirm(viewer));

        int backSlot = MenuLayout.reserve(used,
                settings.slot("menus.moderation.slots.back", 45), 45);
        setButton(backSlot, ItemBuilder.of(settings.icon("menus.moderation.icons.back", Material.ARROW))
                .name(messages, "<#5CE65C>« Back")
                .loreLine(messages, "<#9CA3AF>Return to online players")
                .build(), DashboardPermissions.STAFF_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new StaffOnlinePlayersMenu(facade));
        });

        int closeSlot = MenuLayout.reserve(used,
                settings.slot("menus.moderation.slots.close", 53), 53);
        setButton(closeSlot, ItemBuilder.of(settings.icon("menus.moderation.icons.close", Material.BARRIER))
                .name(messages, "<#FB7185>Close")
                .loreLine(messages, "<#9CA3AF>Close this menu")
                .build(), DashboardPermissions.STAFF_DASHBOARD, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }

    private void placeAction(
            Set<Integer> used,
            GuiSettings settings,
            MessageService messages,
            Player viewer,
            String key,
            int defaultSlot,
            String label,
            Material fallbackIcon,
            List<String> lore,
            String permission,
            Consumer<InventoryClickEvent> handler
    ) {
        int slot = MenuLayout.reserve(used,
                settings.slot("menus.moderation.slots." + key, defaultSlot), defaultSlot);
        ItemBuilder builder = ItemBuilder.of(
                        settings.icon("menus.moderation.icons." + key, fallbackIcon))
                .name(messages, "<#5CE65C>" + label);
        for (String line : lore) {
            builder.loreLine(messages, line);
        }
        setButton(slot, builder.build(), permission, handler);
    }

    private String safeTargetForLore() {
        return DashboardText.safe(targetName);
    }

    private void toggleVanish(Player viewer) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer, DashboardPermissions.VANISH)) {
            return;
        }
        playClickSound(viewer);
        DashboardFeedback.runCommand(viewer, "vanish");
    }

    private void runModeration(Player viewer, String permission, String command, boolean requireOnline) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer, permission)) {
            return;
        }
        Optional<String> safeName = DashboardText.safePlayerName(targetName);
        if (safeName.isEmpty()) {
            playErrorSound(viewer);
            messages.sendRaw(viewer, "<prefix><#FB7185>Invalid target player name.", Map.of());
            return;
        }
        if (requireOnline && !isTargetOnline()) {
            playErrorSound(viewer);
            messages.sendRaw(viewer, "<prefix><#FB7185>That player is no longer online.", Map.of());
            return;
        }
        playClickSound(viewer);
        DashboardFeedback.runCommand(viewer, command + " " + safeName.get());
    }

    private void openWarnPrompt(Player viewer) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer, DashboardPermissions.MOD_WARN)) {
            return;
        }
        Optional<String> safeName = DashboardText.safePlayerName(targetName);
        if (safeName.isEmpty()) {
            playErrorSound(viewer);
            messages.sendRaw(viewer, "<prefix><#FB7185>Invalid target player name.", Map.of());
            return;
        }
        String name = safeName.get();
        playClickSound(viewer);
        viewer.closeInventory();
        facade.guiEngine().chatInput().prompt(
                viewer,
                messages.parse("<prefix><#E5E7EB>Enter warning reason for <#FB7185>" + name
                        + "<#E5E7EB> (or <#FB7185>cancel<#E5E7EB>):"),
                60,
                input -> {
                    if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                            DashboardPermissions.MOD_WARN)) {
                        return;
                    }
                    String reason = input == null || input.isBlank() ? "Staff warning" : input.trim();
                    DashboardFeedback.runCommand(viewer, "warn " + name + " " + reason);
                },
                () -> facade.guiEngine().open(viewer, this)
        );
    }

    private void openBanConfirm(Player viewer) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer, DashboardPermissions.MOD_BAN)) {
            return;
        }
        Optional<String> safeName = DashboardText.safePlayerName(targetName);
        if (safeName.isEmpty()) {
            playErrorSound(viewer);
            messages.sendRaw(viewer, "<prefix><#FB7185>Invalid target player name.", Map.of());
            return;
        }
        String name = safeName.get();
        playClickSound(viewer);
        ConfirmMenu confirm = new ConfirmMenu(
                messages,
                DashboardPermissions.MOD_BAN,
                "Ban " + name,
                List.of(
                        "Target: " + name,
                        "Action: Permanent ban",
                        "Recorded in the staff audit log"
                ),
                () -> {
                    if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                            DashboardPermissions.MOD_BAN)) {
                        return;
                    }
                    playSuccessSound(viewer);
                    DashboardFeedback.runCommand(viewer, "ban " + name);
                },
                () -> facade.guiEngine().open(viewer, this)
        );
        facade.guiEngine().open(viewer, confirm);
    }

    private boolean isTargetOnline() {
        try {
            return Bukkit.getPlayer(targetId) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
