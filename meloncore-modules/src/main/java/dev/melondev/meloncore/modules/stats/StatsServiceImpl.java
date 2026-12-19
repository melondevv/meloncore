package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.model.LeaderboardEntry;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.api.service.StatsService;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Public {@link StatsService} facade registered by the {@code stats} module.
 */
final class StatsServiceImpl implements StatsService {

    private final StatsManager manager;

    StatsServiceImpl(StatsManager manager) {
        this.manager = Objects.requireNonNull(manager, "manager");
    }

    @Override
    public PlayerStatsSnapshot snapshot(UUID playerId) {
        return manager.snapshot(playerId);
    }

    @Override
    public List<LeaderboardEntry> top(String metric, int limit) {
        return manager.top(metric, limit);
    }

    @Override
    public Collection<AchievementRecord> achievements() {
        return List.copyOf(manager.achievementDefinitions());
    }

    @Override
    public boolean hasAchievement(UUID playerId, String achievementId) {
        return manager.hasAchievement(playerId, achievementId);
    }
}
