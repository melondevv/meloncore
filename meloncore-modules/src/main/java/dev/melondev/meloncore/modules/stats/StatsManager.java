package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.model.LeaderboardEntry;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Core statistics domain engine: online accumulators, batched async YAML persistence,
 * idempotent achievement evaluation, and async-cached immutable leaderboards.
 * <p>
 * Every public read path is lock-light: online snapshots use per-player monitors and
 * {@link #top(String, int)} is an O(1) lookup against an immutable volatile map.
 */
final class StatsManager {

    private static final String STATS_KEYS_SECTION = "metrics";

    private final PlayerDataRepository playerData;
    private final YamlFileStore fileStore;
    private final Path leaderboardsFile;
    private final LongSupplier clockMillis;
    private final BiConsumer<UUID, AchievementRecord> unlockHandler;
    private final Logger logger;

    private final Map<UUID, PlayerStatsState> active = new ConcurrentHashMap<>();
    private final Object rebuildLock = new Object();

    private volatile StatsSettings settings;
    private volatile Map<String, List<LeaderboardEntry>> leaderboardCache = Map.of();

    StatsManager(
            PlayerDataRepository playerData,
            YamlFileStore fileStore,
            Path leaderboardsFile,
            StatsSettings settings,
            LongSupplier clockMillis,
            BiConsumer<UUID, AchievementRecord> unlockHandler,
            Logger logger
    ) {
        this.playerData = Objects.requireNonNull(playerData, "playerData");
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.leaderboardsFile = Objects.requireNonNull(leaderboardsFile, "leaderboardsFile");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
        this.unlockHandler = unlockHandler == null ? (id, rec) -> {} : unlockHandler;
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    StatsSettings settings() {
        return settings;
    }

    void applySettings(StatsSettings updated) {
        this.settings = Objects.requireNonNull(updated, "updated");
    }

    Path leaderboardsFile() {
        return leaderboardsFile;
    }

    long now() {
        return clockMillis.getAsLong();
    }

    // ------------------------------------------------------------------
    // Session lifecycle
    // ------------------------------------------------------------------

    PlayerStatsState loadForJoin(UUID playerId, String playerName) {
        Objects.requireNonNull(playerId, "playerId");
        long now = now();
        return active.compute(playerId, (id, existing) -> {
            if (existing != null) {
                existing.updateName(playerName);
                existing.resumePlaytime(now);
                return existing;
            }
            YamlConfiguration yaml = playerData.getOrLoad(id);
            PlayerStatsState state = StatsYaml.loadState(id, yaml, playerName);
            state.updateName(playerName);
            state.resumePlaytime(now);
            return state;
        });
    }

    void recordQuit(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        PlayerStatsState state = active.remove(playerId);
        if (state == null) {
            return;
        }
        long now = now();
        state.accountPlaytime(now);
        state.pausePlaytime(now);
        evaluateAchievements(playerId, state);
        if (settings.saveOnQuit()) {
            persistState(state, now, false);
            playerData.saveAndEvict(playerId);
        }
    }

    /**
     * Periodic batched flush: credits elapsed playtime, evaluates playtime achievements,
     * and asynchronously persists only dirty online snapshots.
     *
     * @return number of players persisted
     */
    int flushDirty() {
        long now = now();
        int persisted = 0;
        for (Map.Entry<UUID, PlayerStatsState> entry : active.entrySet()) {
            PlayerStatsState state = entry.getValue();
            state.accountPlaytime(now);
            evaluateAchievements(entry.getKey(), state);
            if (active.get(entry.getKey()) == state && state.isDirty()) {
                persistState(state, now, true);
                persisted++;
            }
        }
        return persisted;
    }

    /**
     * Flushes every online player's snapshot without evicting repository cache entries.
     * Called from module disable; core then saves all cached player data during shutdown.
     */
    void saveAllOnlineAndClear() {
        long now = now();
        boolean save = settings.saveOnDisable();
        for (Map.Entry<UUID, PlayerStatsState> entry : active.entrySet()) {
            PlayerStatsState state = entry.getValue();
            state.accountPlaytime(now);
            state.pausePlaytime(now);
            if (save) {
                evaluateAchievements(entry.getKey(), state);
                persistState(state, now, false);
            }
        }
        active.clear();
    }

    void clearActive() {
        active.clear();
    }

    int activeCount() {
        return active.size();
    }

    private void persistState(PlayerStatsState state, long now, boolean requireActive) {
        synchronized (state) {
            if (requireActive && active.get(state.playerId()) != state) {
                return;
            }
            PlayerStatsState.CapturedSnapshot captured = state.capture(now);
            playerData.updateAndSave(state.playerId(), yaml ->
                    StatsYaml.writeSnapshot(yaml, captured.snapshot()));
            state.markPersisted(captured.revision());
        }
    }

    // ------------------------------------------------------------------
    // Stat mutations + achievement evaluation
    // ------------------------------------------------------------------

    void recordPlayerKill(UUID killerId) {
        PlayerStatsState state = active.get(killerId);
        if (state == null) {
            return;
        }
        state.recordKill();
        evaluateAchievements(killerId, state);
    }

    void recordPlayerDeath(UUID victimId) {
        PlayerStatsState state = active.get(victimId);
        if (state == null) {
            return;
        }
        state.recordDeath();
        evaluateAchievements(victimId, state);
    }

    void recordMobKill(UUID killerId) {
        PlayerStatsState state = active.get(killerId);
        if (state == null) {
            return;
        }
        state.recordMobKill();
        evaluateAchievements(killerId, state);
    }

    void recordBlockBreak(UUID playerId) {
        PlayerStatsState state = active.get(playerId);
        if (state == null) {
            return;
        }
        state.recordBlockBreak();
        evaluateAchievements(playerId, state);
    }

    void recordBlockPlace(UUID playerId) {
        PlayerStatsState state = active.get(playerId);
        if (state == null) {
            return;
        }
        state.recordBlockPlace();
        evaluateAchievements(playerId, state);
    }

    void reevaluateAchievements() {
        for (Map.Entry<UUID, PlayerStatsState> entry : active.entrySet()) {
            evaluateAchievements(entry.getKey(), entry.getValue());
        }
    }

    private void evaluateAchievements(UUID playerId, PlayerStatsState state) {
        List<AchievementRecord> newlyUnlocked = new ArrayList<>();
        long now = now();
        synchronized (state) {
            PlayerStatsSnapshot snapshot = state.snapshot(now);
            for (AchievementRecord record : settings.achievements().values()) {
                if (state.hasAchievement(record.id())) {
                    continue;
                }
                StatsMetric.OptionalDoubleValue current = StatsMetric.resolveStatValue(snapshot, record.metric());
                if (current.present() && current.value() >= (double) record.threshold()) {
                    if (state.unlockAchievement(record.id())) {
                        newlyUnlocked.add(record);
                    }
                }
            }
        }
        for (AchievementRecord record : newlyUnlocked) {
            try {
                unlockHandler.accept(playerId, record);
            } catch (Throwable ex) {
                logger.log(Level.WARNING, "[MelonCore/stats] Failed handling achievement unlock '"
                        + record.id() + "' for " + playerId, ex);
            }
        }
    }

    // ------------------------------------------------------------------
    // Queries (StatsService backing)
    // ------------------------------------------------------------------

    PlayerStatsSnapshot snapshot(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        PlayerStatsState state = active.get(playerId);
        if (state != null) {
            return state.snapshot(now());
        }
        YamlConfiguration yaml = playerData.getOrLoad(playerId);
        return StatsYaml.snapshotFromYaml(playerId, yaml);
    }

    List<LeaderboardEntry> top(String metricKey, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        Optional<StatsMetric> parsed = StatsMetric.parse(metricKey);
        if (parsed.isEmpty()) {
            return List.of();
        }
        List<LeaderboardEntry> entries = leaderboardCache.get(parsed.get().key());
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        if (limit >= entries.size()) {
            return entries;
        }
        return List.copyOf(entries.subList(0, limit));
    }

    List<AchievementRecord> achievementDefinitions() {
        return settings.achievementList();
    }

    boolean hasAchievement(UUID playerId, String achievementId) {
        Objects.requireNonNull(playerId, "playerId");
        if (achievementId == null || achievementId.isBlank()) {
            return false;
        }
        PlayerStatsState state = active.get(playerId);
        if (state != null) {
            return state.hasAchievement(achievementId);
        }
        YamlConfiguration yaml = playerData.getOrLoad(playerId);
        return yaml.getStringList(StatsYaml.UNLOCKED_PATH).contains(achievementId);
    }

    // ------------------------------------------------------------------
    // Async leaderboard rebuild + persistence
    // ------------------------------------------------------------------

    void rebuildLeaderboards() {
        synchronized (rebuildLock) {
            Map<UUID, PlayerStatsSnapshot> combined = new HashMap<>();
            try {
                long now = now();
                for (UUID id : playerData.listStoredPlayers()) {
                    YamlConfiguration yaml = fileStore.loadSafe(playerData.fileFor(id));
                    if (!StatsYaml.readStatsSectionPresence(yaml)) {
                        continue;
                    }
                    combined.put(id, StatsYaml.snapshotFromYaml(id, yaml));
                }
                // Online accumulators are authoritative over their last persisted YAML snapshot.
                for (Map.Entry<UUID, PlayerStatsState> entry : active.entrySet()) {
                    combined.put(entry.getKey(), entry.getValue().snapshot(now));
                }
            } catch (IOException ex) {
                logger.log(Level.WARNING, "[MelonCore/stats] Leaderboard rebuild aborted; keeping previous cache", ex);
                return;
            }

            StatsSettings current = this.settings;
            Map<String, List<LeaderboardEntry>> built = new LinkedHashMap<>();
            int maxSize = current.leaderboardSize();
            for (StatsMetric metric : current.leaderboardMetrics()) {
                List<RankedSnapshot> ranked = new ArrayList<>();
                for (PlayerStatsSnapshot snapshot : combined.values()) {
                    double value = metric.extract(snapshot);
                    if (!Double.isFinite(value) || value <= 0.0d) {
                        continue;
                    }
                    ranked.add(new RankedSnapshot(snapshot, value));
                }
                ranked.sort(RANK_ORDER);
                List<LeaderboardEntry> entries = new ArrayList<>(Math.min(maxSize, ranked.size()));
                int rank = 1;
                for (int i = 0; i < ranked.size() && i < maxSize; i++) {
                    RankedSnapshot row = ranked.get(i);
                    entries.add(new LeaderboardEntry(
                            rank++,
                            row.snapshot().playerId(),
                            row.snapshot().lastKnownName(),
                            metric.key(),
                            row.value()
                    ));
                }
                built.put(metric.key(), List.copyOf(entries));
            }

            this.leaderboardCache = Map.copyOf(built);
            if (current.leaderboardPersist()) {
                persistLeaderboards(this.leaderboardCache);
            }
        }
    }

    private void persistLeaderboards(Map<String, List<LeaderboardEntry>> cache) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", 1);
        yaml.set("updated-at", java.time.Instant.ofEpochMilli(now()).toString());
        for (Map.Entry<String, List<LeaderboardEntry>> metricEntry : cache.entrySet()) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (LeaderboardEntry entry : metricEntry.getValue()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("rank", entry.rank());
                row.put("uuid", entry.playerId().toString());
                row.put("player-name", entry.playerName());
                row.put("value", entry.value());
                rows.add(row);
            }
            yaml.set(STATS_KEYS_SECTION + "." + metricEntry.getKey(), rows);
        }
        try {
            if (leaderboardsFile.getParent() != null) {
                Files.createDirectories(leaderboardsFile.getParent());
            }
            fileStore.saveAsync(leaderboardsFile, yaml);
        } catch (IOException ex) {
            logger.log(Level.WARNING, "[MelonCore/stats] Failed persisting leaderboard snapshot to "
                    + leaderboardsFile, ex);
        }
    }

    void loadPersistedLeaderboards() {
        YamlConfiguration yaml = fileStore.loadSafe(leaderboardsFile);
        Map<String, List<LeaderboardEntry>> decoded = decodePersisted(yaml);
        if (!decoded.isEmpty()) {
            this.leaderboardCache = Map.copyOf(decoded);
        }
    }

    private static Map<String, List<LeaderboardEntry>> decodePersisted(YamlConfiguration yaml) {
        if (yaml == null) {
            return Map.of();
        }
        ConfigurationSection metricsSection = yaml.getConfigurationSection(STATS_KEYS_SECTION);
        if (metricsSection == null) {
            return Map.of();
        }
        Map<String, List<LeaderboardEntry>> decoded = new LinkedHashMap<>();
        for (String rawKey : metricsSection.getKeys(false)) {
            Optional<StatsMetric> metric = StatsMetric.parse(rawKey);
            if (metric.isEmpty()) {
                continue;
            }
            List<Map<?, ?>> rows = metricsSection.getMapList(rawKey);
            List<LeaderboardEntry> entries = new ArrayList<>();
            for (Map<?, ?> row : rows) {
                Object rawUuid = row.get("uuid");
                Object rawValue = row.get("value");
                if (!(rawUuid instanceof String uuidText) || !(rawValue instanceof Number valueNumber)) {
                    continue;
                }
                UUID id;
                try {
                    id = UUID.fromString(uuidText);
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                String name = row.get("player-name") instanceof String s && !s.isBlank()
                        ? s : "Unknown";
                int rank = row.get("rank") instanceof Number rankNumber
                        ? rankNumber.intValue()
                        : entries.size() + 1;
                entries.add(new LeaderboardEntry(rank, id, name, metric.get().key(), valueNumber.doubleValue()));
            }
            if (!entries.isEmpty()) {
                entries.sort(Comparator.comparingInt(LeaderboardEntry::rank));
                decoded.put(metric.get().key(), List.copyOf(entries));
            }
        }
        return decoded;
    }

    private record RankedSnapshot(PlayerStatsSnapshot snapshot, double value) {}

    /**
     * Deterministic ranking: higher value first, ties broken by player name (case-insensitive)
     * then UUID string so equal scores always produce a stable ordering across machines.
     */
    private static final Comparator<RankedSnapshot> RANK_ORDER =
            Comparator.comparingDouble(RankedSnapshot::value).reversed()
                    .thenComparing(row -> row.snapshot().lastKnownName(), String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(row -> row.snapshot().playerId().toString());
}
