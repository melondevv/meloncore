package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.service.CustomContentService;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only paginated catalog of registered custom items sourced only via CustomContentService.
 * Items are displayed as icons; all clicks are locked by GuiEngine so nothing can be taken out.
 */
final class CustomItemsCatalogMenu extends PagedMenu<String> {

    private static final String DEFAULT_TITLE = "<#1B1F24>Custom <#5CE65C>Items";
    private final DashboardNavigationFacade facade;

    CustomItemsCatalogMenu(DashboardNavigationFacade facade) {
        super(facade.messages().parse(
                        facade.settings().title("menus.custom-items.title", DEFAULT_TITLE)),
                DashboardPermissions.PLAYER_DASHBOARD, facade.messages(), facade.guiEngine());
        this.facade = facade;
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected List<String> loadItems(Player viewer, String filterQuery) {
        CustomContentService service = facade.services().find(CustomContentService.class).orElse(null);
        if (service == null) {
            return List.of();
        }
        try {
            Set<String> ids = service.customItemIds();
            if (ids == null || ids.isEmpty()) {
                return List.of();
            }
            String query = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
            return ids.stream()
                    .filter(id -> id != null && !id.isBlank())
                    .filter(id -> query.isEmpty() || id.toLowerCase(Locale.ROOT).contains(query))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    @Override
    protected Button renderEntry(Player viewer, String itemId) {
        ItemStack icon = null;
        CustomContentService service = facade.services().find(CustomContentService.class).orElse(null);
        if (service != null) {
            try {
                icon = service.createCustomItem(itemId, 1).orElse(null);
            } catch (Throwable ignored) {
                icon = null;
            }
        }
        if (icon == null) {
            icon = ItemBuilder.of(Material.AMETHYST_SHARD)
                    .name(messages, "<#5CE65C>" + DashboardText.escape(itemId))
                    .loreLine(messages, "<#9CA3AF>Custom item catalog entry")
                    .build();
        }
        return new Button(icon, DashboardPermissions.PLAYER_DASHBOARD, event -> {
            playClickSound(viewer);
            messages.sendRaw(viewer, "<prefix><#E5E7EB>Custom item: <#5CE65C>"
                    + DashboardText.escape(itemId), Map.of());
        });
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return () -> facade.guiEngine().open(viewer,
                new PlayerDashboardMenu.PlayerCategoryMenu(facade, PlayerDashboardMenu.Category.CUSTOM));
    }
}
