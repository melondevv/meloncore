package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Paginated achievements collection showing unlocked vs locked state and live progress.
 */
final class AchievementsMenu extends PagedMenu<AchievementRecord> {

    private final StatsModule module;

    AchievementsMenu(StatsModule module) {
        super(module.messages().parse(
                        "<#1B1F24><bold>Achievements</bold> <#5CE65C>» <#E5E7EB>Collection",
                        Map.of()),
                "meloncore.achievements.view",
                module.messages(),
                module.context().gui());
        this.module = module;
    }

    @Override
    protected List<AchievementRecord> loadItems(Player viewer, String filterQuery) {
        List<AchievementRecord> all = module.statsManager().achievementDefinitions();
        if (filterQuery == null || filterQuery.isBlank()) {
            return all;
        }
        String needle = filterQuery.toLowerCase(Locale.ROOT);
        return all.stream()
                .filter(record -> record.id().toLowerCase(Locale.ROOT).contains(needle)
                        || record.title().toLowerCase(Locale.ROOT).contains(needle)
                        || record.description().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return () -> module.openStats(viewer, viewer.getUniqueId());
    }

    @Override
    protected Button renderEntry(Player viewer, AchievementRecord record) {
        boolean unlocked = module.statsService().hasAchievement(viewer.getUniqueId(), record.id());
        PlayerStatsSnapshot snapshot = module.statsManager().snapshot(viewer.getUniqueId());
        StatsMetric.OptionalDoubleValue metricValue = StatsMetric.resolveStatValue(snapshot, record.metric());
        double progress = metricValue.present() ? metricValue.value() : 0.0d;

        Material icon = StatsSettings.resolveMaterial(record.iconMaterial());
        if (icon == null) {
            icon = Material.STONE;
        }

        String progressText = StatsFormat.achievementProgress(record.metric(), progress);
        String targetText = StatsFormat.achievementProgress(record.metric(), (double) record.threshold());

        var item = ItemBuilder.of(icon)
                .rawName(messages.parse(
                        unlocked ? "<#5CE65C>✔ <title>" : "<#9CA3AF>✖ <title>",
                        Map.of("title", record.title())))
                .loreLine(messages, "<#9CA3AF>" + record.description())
                .loreLine(messages, unlocked
                        ? "<#5CE65C>Status: Unlocked"
                        : "<#FBBF24>Status: Locked")
                .loreLine(messages, "<#9CA3AF>Progress: <#E5E7EB>" + progressText
                        + "<#9CA3AF>/<#E5E7EB>" + targetText)
                .loreLine(messages, "<#9CA3AF>Metric: <#E5E7EB>" + record.metric())
                .hideAttributes()
                .glow(unlocked)
                .build();
        return new Button(item, "", null);
    }
}
