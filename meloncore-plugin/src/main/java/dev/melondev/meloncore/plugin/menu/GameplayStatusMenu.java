package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.RestrictionService;
import dev.melondev.meloncore.api.service.WorldRuleService;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only gameplay status view with safe API-service fallbacks when a module is disabled.
 */
final class GameplayStatusMenu extends MelonMenu {

    private static final String DEFAULT_TITLE = "<#1B1F24>Gameplay <#5CE65C>Status";
    private final DashboardNavigationFacade facade;

    GameplayStatusMenu(DashboardNavigationFacade facade) {
        super(6, facade.messages().parse(
                        facade.settings().title("menus.player-status.title", DEFAULT_TITLE)),
                DashboardPermissions.PLAYER_DASHBOARD);
        this.facade = facade;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        GuiSettings settings = facade.settings();
        MessageService messages = facade.messages();
        Set<Integer> used = new HashSet<>();

        RestrictionService restrictions = facade.services().find(RestrictionService.class).orElse(null);
        String afkStatus;
        try {
            boolean afk = restrictions != null && restrictions.isAfk(viewer.getUniqueId());
            afkStatus = afk ? "<#FBBF24>AFK" : "<#5CE65C>Active";
        } catch (Throwable ignored) {
            afkStatus = "<#9CA3AF>Unavailable";
        }
        int afkSlot = MenuLayout.reserve(used, settings.slot("menus.player-status.slots.afk", 11), 11);
        setButton(afkSlot, ItemBuilder.of(settings.icon("menus.player.icons.afk", Material.CLOCK))
                .name(messages, "<#5CE65C>AFK Toggle")
                .loreLine(messages, "<#E5E7EB>Current status: " + afkStatus)
                .loreLine(messages, "<#9CA3AF>Click to run <#34D399>/afk")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "afk");
        });

        CombatService combat = facade.services().find(CombatService.class).orElse(null);
        WorldRuleService worldRules = facade.services().find(WorldRuleService.class).orElse(null);
        String pvpStatus = "<#9CA3AF>Unavailable";
        if (combat != null) {
            try {
                pvpStatus = combat.isPvpEnabled() ? "<#5CE65C>Enabled" : "<#FB7185>Disabled";
            } catch (Throwable ignored) {
                pvpStatus = "<#9CA3AF>Unavailable";
            }
        }
        String graceStatus = "<#9CA3AF>Unavailable";
        try {
            if (worldRules != null) {
                boolean active = worldRules.isGracePeriodActive();
                long remaining = worldRules.graceRemainingSeconds();
                graceStatus = active
                        ? "<#FBBF24>Active (" + DashboardText.formatSeconds(remaining) + ")"
                        : "<#9CA3AF>Inactive";
            } else if (combat != null) {
                boolean active = combat.isGraceActive();
                long remaining = combat.graceRemainingSeconds();
                graceStatus = active
                        ? "<#FBBF24>Active (" + DashboardText.formatSeconds(remaining) + ")"
                        : "<#9CA3AF>Inactive";
            }
        } catch (Throwable ignored) {
            graceStatus = "<#9CA3AF>Unavailable";
        }
        int pvpSlot = MenuLayout.reserve(used,
                settings.slot("menus.player-status.slots.pvp-grace", 13), 13);
        setButton(pvpSlot, ItemBuilder.of(
                        settings.icon("menus.player.icons.pvp-grace", Material.DIAMOND_CHESTPLATE))
                .name(messages, "<#5CE65C>PvP & Grace Status")
                .loreLine(messages, "<#E5E7EB>PvP: " + pvpStatus)
                .loreLine(messages, "<#E5E7EB>Grace period: " + graceStatus)
                .loreLine(messages, "<#9CA3AF>Shows current world combat rules")
                .build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {});

        String combatStatus = "<#9CA3AF>Unavailable";
        String combatDetail = null;
        if (combat != null) {
            try {
                if (combat.isInCombat(viewer.getUniqueId())) {
                    Optional<CombatTagSnapshot> tag = combat.getTag(viewer.getUniqueId());
                    if (tag.isPresent()) {
                        long remaining = tag.get().remainingSeconds(Instant.now());
                        combatStatus = "<#FB7185>Tagged (" + DashboardText.formatSeconds(remaining) + ")";
                        combatDetail = "<#9CA3AF>Reason: <#E5E7EB>" + DashboardText.safe(tag.get().reason());
                    } else {
                        combatStatus = "<#FB7185>Tagged";
                    }
                } else {
                    combatStatus = "<#5CE65C>Not in combat";
                }
            } catch (Throwable ignored) {
                combatStatus = "<#9CA3AF>Unavailable";
                combatDetail = null;
            }
        }
        int combatSlot = MenuLayout.reserve(used,
                settings.slot("menus.player-status.slots.combat", 15), 15);
        ItemBuilder combatItem = ItemBuilder.of(
                        settings.icon("menus.player.icons.combat-status", Material.SHIELD))
                .name(messages, "<#5CE65C>Combat Tag")
                .loreLine(messages, "<#E5E7EB>Status: " + combatStatus);
        if (combatDetail != null) {
            combatItem.loreLine(messages, combatDetail);
        }
        combatItem.loreLine(messages, "<#9CA3AF>Combat tag prevents safe logout");
        setButton(combatSlot, combatItem.build(), DashboardPermissions.PLAYER_DASHBOARD, event -> {});

        int backSlot = MenuLayout.reserve(used,
                settings.slot("menus.player-status.slots.back", 45), 45);
        setButton(backSlot, backButton(messages), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.openPlayerDashboard(viewer);
        });

        int closeSlot = MenuLayout.reserve(used,
                settings.slot("menus.player-status.slots.close", 53), 53);
        setButton(closeSlot, closeButton(messages), DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }
}
