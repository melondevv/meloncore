package dev.melondev.meloncore.api.service;

import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.model.LeaderboardEntry;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface StatsService {

    PlayerStatsSnapshot snapshot(UUID playerId);

    List<LeaderboardEntry> top(String metric, int limit);

    Collection<AchievementRecord> achievements();

    boolean hasAchievement(UUID playerId, String achievementId);
}
