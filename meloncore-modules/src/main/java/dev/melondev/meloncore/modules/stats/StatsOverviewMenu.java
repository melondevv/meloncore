package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Dark charcoal + melon-green overview of a single player's tracked statistics.
 */
final class StatsOverviewMenu extends MelonMenu {

    private final StatsModule module;
    private final MessageService messages;
    private final UUID targetId;

    StatsOverviewMenu(StatsModule module, UUID targetId, String requiredPermission) {
        super(5, module.messages().parse(
                        "<#1B1F24><bold>Stats</bold> <#5CE65C>» <#E5E7EB><player>",
                        Map.of("player", module.statsManager().snapshot(targetId).lastKnownName())),
                requiredPermission);
        this.module = module;
        this.messages = module.messages();
        this.targetId = targetId;
    }

    @Override
    protected void populate(Player viewer, Inventory inventory) {
        fillFrame(inventory);
        PlayerStatsSnapshot snapshot = module.statsManager().snapshot(targetId);

        OfflinePlayer owner = resolveOwner(targetId);
        ItemBuilder head = ItemBuilder.of(Material.PLAYER_HEAD)
                .skullOwner(owner)
                .rawName(messages.parse("<#5CE65C><bold><player></bold></#5CE65C>",
                        Map.of("player", snapshot.lastKnownName())))
                .loreLine(messages, "<#9CA3AF>Player Statistics")
                .loreLine(messages, "<#9CA3AF>KDR: <#5CE65C>"
                        + String.format(Locale.ROOT, "%.2f", snapshot.kdr()))
                .loreLine(messages, "<#9CA3AF>Playtime: <#5CE65C>"
                        + StatsFormat.playtime(snapshot.playtimeSeconds()));
        setButton(13, head.build(), "", null);

        setButton(11, statItem(Material.IRON_SWORD, "Kills",
                formatNumber(snapshot.kills()), "Player eliminations"), "", null);
        setButton(15, statItem(Material.SKELETON_SKULL, "Deaths",
                formatNumber(snapshot.deaths()), "Times defeated"), "", null);

        setButton(19, statItem(Material.COMPASS, "KDR",
                String.format(Locale.ROOT, "%.2f", snapshot.kdr()), "Kills per death"), "", null);
        setButton(21, statItem(Material.FIRE_CHARGE, "Current Streak",
                formatNumber(snapshot.currentKillStreak()), "Kills without dying"), "", null);
        setButton(23, statItem(Material.BLAZE_POWDER, "Best Streak",
                formatNumber(snapshot.bestKillStreak()), "Longest kill streak"), "", null);
        setButton(25, statItem(Material.CLOCK, "Playtime",
                StatsFormat.playtime(snapshot.playtimeSeconds()), "Total time played"), "", null);

        setButton(29, statItem(Material.BOW, "Mob Kills",
                formatNumber(snapshot.mobKills()), "Hostile and passive mobs defeated"), "", null);
        setButton(31, statItem(Material.DIAMOND_PICKAXE, "Blocks Broken",
                formatNumber(snapshot.blocksBroken()), "Blocks mined"), "", null);
        setButton(33, statItem(Material.BRICKS, "Blocks Placed",
                formatNumber(snapshot.blocksPlaced()), "Blocks placed"), "", null);

        setButton(38, ItemBuilder.of(Material.GOLD_INGOT)
                .name(messages, "<#5CE65C><bold>Leaderboards</bold>")
                .loreLine(messages, "<#9CA3AF>Browse top players across metrics")
                .loreLine(messages, "<#5CE65C>Click to open")
                .build(), "meloncore.leaderboard.view", event -> {
            playClickSound(viewer);
            module.openLeaderboard(viewer, "kills");
        });

        setButton(42, ItemBuilder.of(Material.NETHER_STAR)
                .name(messages, "<#5CE65C><bold>Achievements</bold>")
                .loreLine(messages, "<#9CA3AF>View unlocked and locked milestones")
                .loreLine(messages, "<#5CE65C>Click to open")
                .build(), "meloncore.achievements.view", event -> {
            playClickSound(viewer);
            module.openAchievements(viewer);
        });

        setButton(40, closeButton(messages), "", event -> {
            playClickSound(viewer);
            viewer.closeInventory();
        });
    }

    private org.bukkit.inventory.ItemStack statItem(Material icon, String label, String value, String hint) {
        return ItemBuilder.of(icon)
                .name(messages, "<#9CA3AF>" + label)
                .loreLine(messages, "<#E5E7EB>" + value)
                .loreLine(messages, "<#9CA3AF>" + hint)
                .hideAttributes()
                .build();
    }

    private static String formatNumber(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private static OfflinePlayer resolveOwner(UUID id) {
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
