package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.core.gui.ConfirmMenu;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Searchable, paginated homes menu: left-click teleports, right-click deletes via {@link ConfirmMenu}.
 */
final class HomesMenu extends PagedMenu<HomeRecord> {

    private final TeleportModule module;

    HomesMenu(TeleportModule module, MessageService messages, GuiEngine guiEngine) {
        super(messages.parse("<#1B1F24>Your Homes"), TeleportModule.PERM_HOME_USE, messages, guiEngine);
        this.module = module;
    }

    @Override
    protected List<HomeRecord> loadItems(Player viewer, String filterQuery) {
        String query = filterQuery == null ? "" : filterQuery.trim().toLowerCase(Locale.ROOT);
        return module.manager().homes(viewer.getUniqueId()).stream()
                .filter(home -> query.isEmpty() || home.name().contains(query))
                .sorted(Comparator.comparing(HomeRecord::name))
                .toList();
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return () -> module.openHub(viewer);
    }

    @Override
    protected Button renderEntry(Player viewer, HomeRecord home) {
        ItemStack icon = ItemBuilder.of(Material.RED_BED)
                .name(messages, "<#5CE65C><bold>" + home.name())
                .loreLine(messages, "<#9CA3AF>World: <#E5E7EB>" + home.worldName())
                .loreLine(messages, "<#9CA3AF>Coords: <#E5E7EB>"
                        + String.format(Locale.ROOT, "%.1f, %.1f, %.1f", home.x(), home.y(), home.z()))
                .loreLine(messages, "<#9CA3AF>Left-click: <#5CE65C>Teleport")
                .loreLine(messages, "<#9CA3AF>Right-click: <#FB7185>Delete")
                .hideAttributes()
                .build();

        return new Button(icon, TeleportModule.PERM_HOME_USE, event -> {
            if (event.isRightClick()) {
                if (!module.hasPermission(viewer, TeleportModule.PERM_HOME_DELETE)) {
                    module.sendNoPermission(viewer, TeleportModule.PERM_HOME_DELETE);
                    playErrorSound(viewer);
                    return;
                }
                playClickSound(viewer);
                ConfirmMenu confirm = new ConfirmMenu(
                        messages,
                        TeleportModule.PERM_HOME_DELETE,
                        "Delete home " + home.name(),
                        List.of(
                                "World: " + home.worldName(),
                                String.format(Locale.ROOT, "Coords: %.1f, %.1f, %.1f",
                                        home.x(), home.y(), home.z())
                        ),
                        () -> {
                            module.deleteHomeFromCommand(viewer, home.name());
                            module.openHomes(viewer);
                        },
                        () -> module.openHomes(viewer)
                );
                guiEngine.open(viewer, confirm);
            } else if (event.isLeftClick()) {
                playClickSound(viewer);
                viewer.closeInventory();
                module.teleportToHome(viewer, home);
            }
        });
    }
}
