package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.WarpRecord;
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
 * Searchable, paginated warps menu listing only warps the viewer has permission to use.
 */
final class WarpsMenu extends PagedMenu<WarpRecord> {

    private final TeleportModule module;

    WarpsMenu(TeleportModule module, MessageService messages, GuiEngine guiEngine) {
        super(messages.parse("<#1B1F24>Server Warps"), TeleportModule.PERM_WARP_USE, messages, guiEngine);
        this.module = module;
    }

    @Override
    protected List<WarpRecord> loadItems(Player viewer, String filterQuery) {
        String query = filterQuery == null ? "" : filterQuery.trim().toLowerCase(Locale.ROOT);
        return module.manager().warps().stream()
                .filter(warp -> module.canUseWarp(viewer, warp))
                .filter(warp -> query.isEmpty() || warp.name().contains(query))
                .sorted(Comparator.comparing(WarpRecord::name))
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
    protected Button renderEntry(Player viewer, WarpRecord warp) {
        Material material = resolveIcon(warp.iconMaterial());
        ItemBuilder builder = ItemBuilder.of(material)
                .name(messages, "<#5CE65C><bold>" + warp.name())
                .loreLine(messages, "<#9CA3AF>World: <#E5E7EB>" + warp.worldName())
                .loreLine(messages, "<#9CA3AF>Coords: <#E5E7EB>"
                        + String.format(Locale.ROOT, "%.1f, %.1f, %.1f", warp.x(), warp.y(), warp.z()));
        if (warp.permission() != null && !warp.permission().isBlank()) {
            builder.loreLine(messages, "<#9CA3AF>Permission: <#E5E7EB>" + warp.permission());
        }
        builder.loreLine(messages, "<#9CA3AF>Left-click: <#5CE65C>Teleport");
        ItemStack icon = builder.hideAttributes().build();

        return new Button(icon, TeleportModule.PERM_WARP_USE, event -> {
            if (event.isLeftClick()) {
                playClickSound(viewer);
                viewer.closeInventory();
                module.teleportToWarp(viewer, warp);
            }
        });
    }

    private static Material resolveIcon(String raw) {
        if (raw == null || raw.isBlank()) {
            return Material.ENDER_PEARL;
        }
        try {
            Material material = Material.matchMaterial(raw.trim().toUpperCase(Locale.ROOT));
            if (material != null && material != Material.AIR) {
                return material;
            }
        } catch (RuntimeException ignored) {
            // Fall back to default icon on unknown material names
        }
        return Material.ENDER_PEARL;
    }
}
