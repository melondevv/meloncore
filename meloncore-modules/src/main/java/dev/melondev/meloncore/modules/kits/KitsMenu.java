package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Player-facing paginated kits browser with search, cooldown status,
 * left-click claim, and right-click preview.
 */
public final class KitsMenu extends PagedMenu<KitDefinition> {

    private final KitsModule module;

    public KitsMenu(MessageService messages, GuiEngine guiEngine, KitsModule module) {
        super(messages.parse("<#1B1F24>Kits"), "", messages, guiEngine);
        this.module = module;
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected List<KitDefinition> loadItems(Player viewer, String filterQuery) {
        String query = filterQuery == null ? "" : filterQuery.trim().toLowerCase(Locale.ROOT);
        List<KitDefinition> all = module.allDefinitions();
        if (query.isEmpty()) {
            return all;
        }
        return all.stream()
                .filter(kit -> kit.id().toLowerCase(Locale.ROOT).contains(query)
                        || kit.displayName().toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    @Override
    protected Button renderEntry(Player viewer, KitDefinition kit) {
        Material icon = module.resolveIcon(kit.iconMaterial());
        ItemBuilder builder = ItemBuilder.of(icon)
                .name(messages, "<#5CE65C><bold>" + kit.displayName())
                .loreLine(messages, "<#9CA3AF>ID: <#E5E7EB>" + kit.id())
                .loreLine(messages, "<#9CA3AF>Items: <#E5E7EB>" + kit.itemCount());

        Duration cooldown = kit.cooldown();
        if (cooldown.isZero()) {
            builder.loreLine(messages, "<#9CA3AF>Cooldown: <#5CE65C>None");
        } else {
            Duration remaining = module.remainingCooldown(viewer.getUniqueId(), kit.id());
            if (remaining.isZero()) {
                builder.loreLine(messages, "<#9CA3AF>Cooldown: <#E5E7EB>" + KitsModule.formatDuration(cooldown));
            } else {
                builder.loreLine(messages, "<#FBBF24>Cooldown: <#E5E7EB>"
                        + KitsModule.formatDuration(remaining) + " <#9CA3AF>remaining");
            }
        }
        if (kit.permissionRequired()) {
            builder.loreLine(messages, "<#FBBF24>Requires permission: <#E5E7EB>" + kit.permissionNode());
        }
        builder.loreLine(messages, "<#5CE65C>Left-click <#9CA3AF>to claim");
        builder.loreLine(messages, "<#5CE65C>Right-click <#9CA3AF>to preview");

        return new Button(builder.build(), "", event -> {
            if (event.isRightClick()) {
                playClickSound(viewer);
                module.openPreviewMenu(viewer, kit.id());
            } else if (event.isLeftClick()) {
                module.claimKit(viewer, kit.id());
                guiEngine.open(viewer, this);
            }
        });
    }
}
