package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.LeaderboardEntry;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.List;
import java.util.Map;

/**
 * Cached leaderboard browser with a metric switcher row and player-head ranked entries.
 */
final class LeaderboardMenu extends MelonMenu {

    private static final int[] CONTENT_SLOTS = {
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };
    private static final int PER_PAGE = CONTENT_SLOTS.length;

    private final StatsModule module;
    private final MessageService messages;
    private StatsMetric selected;
    private int page;

    LeaderboardMenu(StatsModule module, StatsMetric initial) {
        super(6, module.messages().parse(
                        "<#1B1F24><bold>Leaderboards</bold> <#5CE65C>» <#E5E7EB>Top Players",
                        Map.of()),
                "meloncore.leaderboard.view");
        this.module = module;
        this.messages = module.messages();
        this.selected = initial == null ? StatsMetric.KILLS : initial;
        this.page = 0;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);

        StatsMetric[] metrics = StatsMetric.values();
        for (int i = 0; i < metrics.length && i < 8; i++) {
            StatsMetric metric = metrics[i];
            boolean active = metric == selected;
            setButton(9 + i, ItemBuilder.of(metric.icon())
                    .name(messages, (active ? "<#5CE65C><bold>" : "<#9CA3AF>") + metric.displayName())
                    .loreLine(messages, active
                            ? "<#5CE65C>Currently viewing"
                            : "<#9CA3AF>Click to switch metric")
                    .glow(active)
                    .hideAttributes()
                    .build(), "", event -> {
                selected = metric;
                page = 0;
                playClickSound(viewer);
                render(viewer, inventory);
            });
        }

        List<LeaderboardEntry> entries = module.statsService().top(selected.key(),
                Math.max(module.settings().leaderboardSize(), 1));
        int totalPages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        if (page >= totalPages) {
            page = totalPages - 1;
        }
        if (page < 0) {
            page = 0;
        }

        if (entries.isEmpty()) {
            setButton(22, ItemBuilder.of(Material.PAPER)
                    .name(messages, "<#9CA3AF>No rankings recorded yet")
                    .loreLine(messages, "<#9CA3AF>Stats update every <#E5E7EB>"
                            + module.settings().leaderboardIntervalSeconds() + "s")
                    .build(), "", null);
        } else {
            int start = page * PER_PAGE;
            for (int i = 0; i < PER_PAGE && start + i < entries.size(); i++) {
                LeaderboardEntry entry = entries.get(start + i);
                OfflinePlayer owner = resolveOwner(entry.playerId());
                String valueText = StatsFormat.metricValue(selected, entry.value());
                ItemBuilder item = ItemBuilder.of(Material.PLAYER_HEAD)
                        .skullOwner(owner)
                        .rawName(messages.parse("<#5CE65C>#<rank> <#E5E7EB><player>",
                                Map.of("rank", String.valueOf(entry.rank()),
                                        "player", entry.playerName())))
                        .loreLine(messages, "<#9CA3AF>" + selected.displayName() + ": <#5CE65C>" + valueText)
                        .loreLine(messages, "<#9CA3AF>UUID: <#E5E7EB>" + entry.playerId());
                setButton(CONTENT_SLOTS[i], item.build(), "", null);
            }
        }

        setButton(45, backButton(messages), "meloncore.stats.view", event -> {
            playClickSound(viewer);
            module.openStats(viewer, viewer.getUniqueId());
        });

        if (page > 0) {
            setButton(48, ItemBuilder.of(Material.SPECTRAL_ARROW)
                    .name(messages, "<#5CE65C>« Previous Page")
                    .loreLine(messages, "<#9CA3AF>Page " + page + " / " + totalPages)
                    .build(), "", event -> {
                page--;
                playClickSound(viewer);
                render(viewer, inventory);
            });
        }

        setButton(49, ItemBuilder.of(Material.PAPER)
                .name(messages, "<#E5E7EB>Page <#5CE65C>" + (page + 1) + "<#9CA3AF>/" + totalPages)
                .loreLine(messages, "<#9CA3AF>" + entries.size() + " ranked player(s)")
                .build(), "", null);

        if (page + 1 < totalPages) {
            setButton(50, ItemBuilder.of(Material.SPECTRAL_ARROW)
                    .name(messages, "<#5CE65C>Next Page »")
                    .loreLine(messages, "<#9CA3AF>Page " + (page + 2) + " / " + totalPages)
                    .build(), "", event -> {
                page++;
                playClickSound(viewer);
                render(viewer, inventory);
            });
        }

        setButton(53, closeButton(messages), "", event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }

    private static OfflinePlayer resolveOwner(java.util.UUID id) {
        Player online = Bukkit.getPlayer(id);
        if (online != null) {
            return online;
        }
        try {
            return Bukkit.getOfflinePlayer(id);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
