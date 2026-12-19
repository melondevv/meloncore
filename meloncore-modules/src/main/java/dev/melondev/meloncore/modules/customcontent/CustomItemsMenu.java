package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Searchable paginated viewer listing every registered custom item and crafting recipe.
 */
public class CustomItemsMenu extends PagedMenu<CustomItemsMenu.Entry> {

    public record Entry(String label, ItemStack icon, Consumer<Player> onClick) {}

    private final Supplier<List<Entry>> entriesSupplier;

    public CustomItemsMenu(MessageService messages, GuiEngine guiEngine, String requiredPermission, Supplier<List<Entry>> entriesSupplier) {
        super(messages.parse("<#1B1F24>Custom Items & Recipes"), requiredPermission, messages, guiEngine);
        this.entriesSupplier = Objects.requireNonNull(entriesSupplier, "entriesSupplier");
    }

    @Override
    protected List<Entry> loadItems(Player viewer, String filterQuery) {
        List<Entry> all = entriesSupplier.get();
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        if (filterQuery == null || filterQuery.isBlank()) {
            return List.copyOf(all);
        }
        String query = filterQuery.toLowerCase(Locale.ROOT).trim();
        List<Entry> filtered = new ArrayList<>();
        for (Entry entry : all) {
            if (entry.label() != null && entry.label().toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(entry);
            }
        }
        return filtered;
    }

    @Override
    protected Button renderEntry(Player viewer, Entry entry) {
        if (entry == null || entry.icon() == null) {
            return null;
        }
        return new MelonMenu.Button(entry.icon(), "", event -> {
            playClickSound(viewer);
            if (entry.onClick() != null) {
                entry.onClick().accept(viewer);
            }
        });
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }
}
