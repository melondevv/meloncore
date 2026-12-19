package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.List;
import java.util.Objects;

/**
 * Reusable 6-row paginated menu with dark charcoal/melon-green border, 28 inner content slots,
 * optional search filter button, and page navigation controls.
 */
public abstract class PagedMenu<T> extends MelonMenu {

    private static final int[] CONTENT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    protected final MessageService messages;
    protected final GuiEngine guiEngine;
    private int page = 0;
    private String searchQuery = "";

    protected PagedMenu(Component title, String requiredPermission, MessageService messages, GuiEngine guiEngine) {
        super(6, title, requiredPermission);
        this.messages = Objects.requireNonNull(messages, "messages");
        this.guiEngine = Objects.requireNonNull(guiEngine, "guiEngine");
    }

    protected abstract List<T> loadItems(Player viewer, String filterQuery);

    protected abstract Button renderEntry(Player viewer, T entry);

    protected boolean supportsSearch() {
        return false;
    }

    protected Runnable backAction(Player viewer) {
        return null;
    }

    public String searchQuery() {
        return searchQuery;
    }

    public void setSearchQuery(String query) {
        this.searchQuery = query == null ? "" : query.trim();
        this.page = 0;
    }

    @Override
    protected final void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        List<T> all = loadItems(viewer, searchQuery);
        int perPage = CONTENT_SLOTS.length;
        int totalPages = Math.max(1, (all.size() + perPage - 1) / perPage);
        if (page >= totalPages) {
            page = totalPages - 1;
        }
        if (page < 0) {
            page = 0;
        }

        int start = page * perPage;
        for (int i = 0; i < perPage && (start + i) < all.size(); i++) {
            T entry = all.get(start + i);
            Button btn = renderEntry(viewer, entry);
            if (btn != null) {
                setButton(CONTENT_SLOTS[i], btn.icon(), btn.requiredPermission(), btn.handler());
            }
        }

        // Previous page
        if (page > 0) {
            setButton(48, ItemBuilder.of(Material.SPECTRAL_ARROW)
                    .name(messages, "<#5CE65C>« Previous Page")
                    .loreLine(messages, "<#9CA3AF>Page " + page + " / " + totalPages)
                    .build(), event -> {
                page--;
                playClickSound(viewer);
                render(viewer, inventory);
            });
        }

        // Page indicator / Search
        if (supportsSearch()) {
            setButton(49, ItemBuilder.of(Material.COMPASS)
                    .name(messages, "<#5CE65C>Search / Filter")
                    .loreLine(messages, searchQuery.isEmpty()
                            ? "<#9CA3AF>Click to filter by keyword"
                            : "<#E5E7EB>Active filter: <#5CE65C>" + searchQuery)
                    .loreLine(messages, "<#9CA3AF>Right-click to clear filter")
                    .build(), event -> {
                playClickSound(viewer);
                if (event.isRightClick()) {
                    setSearchQuery("");
                    render(viewer, inventory);
                } else {
                    viewer.closeInventory();
                    guiEngine.chatInput().prompt(viewer,
                            messages.parse("<prefix><#E5E7EB>Type a search keyword in chat (or <#FB7185>cancel<#E5E7EB>):"),
                            30,
                            input -> {
                                setSearchQuery(input);
                                guiEngine.open(viewer, this);
                            },
                            () -> guiEngine.open(viewer, this));
                }
            });
        } else {
            setButton(49, ItemBuilder.of(Material.PAPER)
                    .name(messages, "<#E5E7EB>Page <#5CE65C>" + (page + 1) + "<#9CA3AF>/" + totalPages)
                    .loreLine(messages, "<#9CA3AF>" + all.size() + " item(s)")
                    .build(), event -> {});
        }

        // Next page
        if (page + 1 < totalPages) {
            setButton(50, ItemBuilder.of(Material.SPECTRAL_ARROW)
                    .name(messages, "<#5CE65C>Next Page »")
                    .loreLine(messages, "<#9CA3AF>Page " + (page + 2) + " / " + totalPages)
                    .build(), event -> {
                page++;
                playClickSound(viewer);
                render(viewer, inventory);
            });
        }

        Runnable back = backAction(viewer);
        if (back != null) {
            setButton(45, backButton(messages), event -> {
                playClickSound(viewer);
                back.run();
            });
        }

        setButton(53, closeButton(messages), event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }
}
