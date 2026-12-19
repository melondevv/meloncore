package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Searchable staff selector of online players rendered with player skulls.
 */
final class StaffOnlinePlayersMenu extends PagedMenu<Player> {

    private static final String DEFAULT_TITLE = "<#1B1F24>Online <#5CE65C>Players";
    private final DashboardNavigationFacade facade;

    StaffOnlinePlayersMenu(DashboardNavigationFacade facade) {
        super(facade.messages().parse(
                        facade.settings().title("menus.staff-players.title", DEFAULT_TITLE)),
                DashboardPermissions.STAFF_DASHBOARD, facade.messages(), facade.guiEngine());
        this.facade = facade;
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected List<Player> loadItems(Player viewer, String filterQuery) {
        List<Player> online = new ArrayList<>();
        String query = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
        try {
            for (Player target : Bukkit.getOnlinePlayers()) {
                if (target == null || target.getName() == null) {
                    continue;
                }
                if (!query.isEmpty() && !target.getName().toLowerCase(Locale.ROOT).contains(query)) {
                    continue;
                }
                online.add(target);
            }
        } catch (Throwable ignored) {
            return List.of();
        }
        online.sort(Comparator.comparing(player -> player.getName() == null ? "" : player.getName(),
                String.CASE_INSENSITIVE_ORDER));
        return online;
    }

    @Override
    protected Button renderEntry(Player viewer, Player target) {
        String targetName = target.getName() == null ? "Unknown" : target.getName();
        UUID targetId = target.getUniqueId();
        ItemBuilder builder = ItemBuilder.of(Material.PLAYER_HEAD)
                .skullOwner(target)
                .name(messages, "<#5CE65C>" + DashboardText.escape(targetName))
                .loreLine(messages, "<#E5E7EB>Click to open moderation actions");

        ModerationService moderation = facade.services().find(ModerationService.class).orElse(null);
        if (moderation != null) {
            try {
                List<String> flags = new ArrayList<>();
                if (moderation.isVanished(targetId)) {
                    flags.add("Vanished");
                }
                if (moderation.isMuted(targetId)) {
                    flags.add("Muted");
                }
                if (moderation.isFrozen(targetId)) {
                    flags.add("Frozen");
                }
                builder.loreLine(messages, "<#9CA3AF>Status: "
                        + (flags.isEmpty()
                        ? "<#5CE65C>Normal"
                        : "<#FBBF24>" + DashboardText.escape(String.join(", ", flags))));
            } catch (Throwable ignored) {
                // Optional service status is best-effort
            }
        }

        ItemStack icon = builder.build();
        return new Button(icon, DashboardPermissions.STAFF_DASHBOARD, event -> {
            if (!DashboardFeedback.require(facade.permissions(), facade.messages(), viewer,
                    DashboardPermissions.STAFF_DASHBOARD)) {
                return;
            }
            playClickSound(viewer);
            facade.guiEngine().open(viewer, new PlayerModerationActionsMenu(facade, targetId, targetName));
        });
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return () -> facade.openStaffDashboard(viewer);
    }
}
