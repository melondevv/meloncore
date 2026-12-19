package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable, validated view of {@code modules/stats.yml}. Parsing clamps numeric values
 * defensively; {@link #validate(YamlConfiguration)} is strict and reports actionable errors
 * before a staged reload can swap live state.
 */
public record StatsSettings(
        boolean saveOnQuit,
        boolean saveOnDisable,
        long flushIntervalSeconds,
        long leaderboardIntervalSeconds,
        int leaderboardSize,
        Set<StatsMetric> leaderboardMetrics,
        boolean leaderboardPersist,
        boolean broadcastAchievements,
        Map<String, AchievementRecord> achievements,
        String achievementUnlockedMessage,
        String achievementBroadcastMessage,
        String playerNotFoundMessage,
        String unknownMetricMessage
) {

    public static final int SCHEMA_VERSION = 1;
    public static final long MIN_FLUSH_SECONDS = 1L;
    public static final long MAX_FLUSH_SECONDS = 3600L;
    public static final long MIN_LEADERBOARD_SECONDS = 5L;
    public static final long MAX_LEADERBOARD_SECONDS = 3600L;
    public static final int MIN_LEADERBOARD_SIZE = 1;
    public static final int MAX_LEADERBOARD_SIZE = 500;
    public static final int DEFAULT_FLUSH_SECONDS = 30;
    public static final int DEFAULT_LEADERBOARD_SECONDS = 60;
    public static final int DEFAULT_LEADERBOARD_SIZE = 50;

    public static final String DEFAULT_ACHIEVEMENT_MESSAGE =
            "<prefix><#5CE65C><bold>Achievement Unlocked!</bold> <#E5E7EB><title> <#9CA3AF>— <description>";
    public static final String DEFAULT_BROADCAST_MESSAGE =
            "<prefix><#5CE65C><player> <#E5E7EB>unlocked the achievement <#5CE65C><title><#E5E7EB>!";
    public static final String DEFAULT_PLAYER_NOT_FOUND =
            "<prefix><#FB7185>No statistics were found for <name>.";
    public static final String DEFAULT_UNKNOWN_METRIC =
            "<prefix><#FB7185>Unknown leaderboard metric '<metric>'. <#9CA3AF>Try: <metrics>";

    private static final Pattern ACHIEVEMENT_ID = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,63}$");

    public StatsSettings {
        leaderboardMetrics = leaderboardMetrics == null || leaderboardMetrics.isEmpty()
                ? Collections.unmodifiableSet(EnumSet.allOf(StatsMetric.class))
                : Collections.unmodifiableSet(EnumSet.copyOf(leaderboardMetrics));
        achievements = achievements == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(achievements));
    }

    public static StatsSettings from(YamlConfiguration yaml) {
        if (yaml == null) {
            return defaults();
        }
        long flush = clampLong(readLong(yaml, "persistence.flush-interval-seconds", DEFAULT_FLUSH_SECONDS),
                MIN_FLUSH_SECONDS, MAX_FLUSH_SECONDS);
        long rebuild = clampLong(readLong(yaml, "leaderboards.rebuild-interval-seconds", DEFAULT_LEADERBOARD_SECONDS),
                MIN_LEADERBOARD_SECONDS, MAX_LEADERBOARD_SECONDS);
        int size = (int) clampLong(readLong(yaml, "leaderboards.size", DEFAULT_LEADERBOARD_SIZE),
                MIN_LEADERBOARD_SIZE, MAX_LEADERBOARD_SIZE);

        Set<StatsMetric> metrics = EnumSet.noneOf(StatsMetric.class);
        List<String> configuredMetrics = yaml.getStringList("leaderboards.metrics");
        if (configuredMetrics.isEmpty()) {
            metrics.addAll(EnumSet.allOf(StatsMetric.class));
        } else {
            for (String raw : configuredMetrics) {
                StatsMetric.parse(raw).ifPresent(metrics::add);
            }
            if (metrics.isEmpty()) {
                metrics.addAll(EnumSet.allOf(StatsMetric.class));
            }
        }

        Map<String, AchievementRecord> achievements = parseAchievements(yaml);

        return new StatsSettings(
                yaml.getBoolean("persistence.save-on-quit", true),
                yaml.getBoolean("persistence.save-on-disable", true),
                flush,
                rebuild,
                size,
                metrics,
                yaml.getBoolean("leaderboards.persist", true),
                yaml.getBoolean("achievements.broadcast", false),
                achievements,
                readMessage(yaml, "messages.achievement-unlocked", DEFAULT_ACHIEVEMENT_MESSAGE),
                readMessage(yaml, "messages.achievement-broadcast", DEFAULT_BROADCAST_MESSAGE),
                readMessage(yaml, "messages.player-not-found", DEFAULT_PLAYER_NOT_FOUND),
                readMessage(yaml, "messages.unknown-metric", DEFAULT_UNKNOWN_METRIC)
        );
    }

    public static StatsSettings defaults() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("persistence.flush-interval-seconds", DEFAULT_FLUSH_SECONDS);
        yaml.set("persistence.save-on-quit", true);
        yaml.set("persistence.save-on-disable", true);
        yaml.set("leaderboards.rebuild-interval-seconds", DEFAULT_LEADERBOARD_SECONDS);
        yaml.set("leaderboards.size", DEFAULT_LEADERBOARD_SIZE);
        yaml.set("leaderboards.persist", true);
        yaml.set("achievements.first-blood.title", "First Blood");
        yaml.set("achievements.first-blood.description", "Land your first player kill.");
        yaml.set("achievements.first-blood.metric", "kills");
        yaml.set("achievements.first-blood.threshold", 1);
        yaml.set("achievements.first-blood.icon", "IRON_SWORD");
        yaml.set("achievements.slayer.title", "Slayer");
        yaml.set("achievements.slayer.description", "Defeat 25 players.");
        yaml.set("achievements.slayer.metric", "kills");
        yaml.set("achievements.slayer.threshold", 25);
        yaml.set("achievements.slayer.icon", "DIAMOND_SWORD");
        yaml.set("achievements.miner.title", "Deep Miner");
        yaml.set("achievements.miner.description", "Break 1,000 blocks.");
        yaml.set("achievements.miner.metric", "blocks-broken");
        yaml.set("achievements.miner.threshold", 1000);
        yaml.set("achievements.miner.icon", "DIAMOND_PICKAXE");
        yaml.set("achievements.builder.title", "Master Builder");
        yaml.set("achievements.builder.description", "Place 1,000 blocks.");
        yaml.set("achievements.builder.metric", "blocks-placed");
        yaml.set("achievements.builder.threshold", 1000);
        yaml.set("achievements.builder.icon", "BRICKS");
        yaml.set("achievements.hunter.title", "Monster Hunter");
        yaml.set("achievements.hunter.description", "Defeat 100 mobs.");
        yaml.set("achievements.hunter.metric", "mob-kills");
        yaml.set("achievements.hunter.threshold", 100);
        yaml.set("achievements.hunter.icon", "BOW");
        yaml.set("achievements.veteran.title", "Veteran");
        yaml.set("achievements.veteran.description", "Play for 10 hours.");
        yaml.set("achievements.veteran.metric", "playtime-seconds");
        yaml.set("achievements.veteran.threshold", 36000);
        yaml.set("achievements.veteran.icon", "CLOCK");
        return from(yaml);
    }

    private static Map<String, AchievementRecord> parseAchievements(YamlConfiguration yaml) {
        ConfigurationSection root = yaml.getConfigurationSection("achievements");
        if (root == null) {
            return Map.of();
        }
        Map<String, AchievementRecord> out = new LinkedHashMap<>();
        for (String id : root.getKeys(false)) {
            if (!root.isConfigurationSection(id)) {
                continue;
            }
            if (!ACHIEVEMENT_ID.matcher(id).matches()) {
                continue;
            }
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) {
                continue;
            }
            String title = sec.getString("title", id);
            String description = sec.getString("description", "");
            String metric = sec.getString("metric", "kills");
            long threshold = Math.max(1L, readLong(sec, "threshold", 1L));
            String icon = sec.getString("icon", "STONE");
            if (!StatsMetric.isSupportedStatKey(metric)) {
                continue;
            }
            out.put(id, new AchievementRecord(id, title, description, metric.trim().toLowerCase(Locale.ROOT),
                    threshold, resolveMaterial(icon) != null ? icon : "STONE"));
        }
        return out;
    }

    private static String readMessage(YamlConfiguration yaml, String path, String fallback) {
        String value = yaml.getString(path);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static long readLong(YamlConfiguration yaml, String path, long fallback) {
        Object raw = yaml.get(path);
        if (raw instanceof Number number) {
            double d = number.doubleValue();
            if (Double.isFinite(d)) {
                return number.longValue();
            }
        }
        return fallback;
    }

    private static long readLong(ConfigurationSection section, String path, long fallback) {
        Object raw = section.get(path);
        if (raw instanceof Number number) {
            double d = number.doubleValue();
            if (Double.isFinite(d)) {
                return number.longValue();
            }
        }
        return fallback;
    }

    private static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    public List<AchievementRecord> achievementList() {
        return List.copyOf(achievements.values());
    }

    public static Material resolveMaterial(String icon) {
        if (icon == null || icon.isBlank()) {
            return null;
        }
        String trimmed = icon.trim();
        try {
            Material matched = Material.matchMaterial(trimmed);
            if (matched != null) {
                return matched;
            }
        } catch (Throwable ignored) {
            // Fall through to explicit enum lookup
        }
        try {
            return Material.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static ValidationResult validate(YamlConfiguration candidate) {
        ValidationResult result = ValidationResult.ok();
        if (candidate == null) {
            return result.error("Configuration is null.");
        }
        if (candidate.contains("enabled") && !(candidate.get("enabled") instanceof Boolean)) {
            result.error("Key 'enabled' must be a boolean (true/false).");
        }

        validateBoolean(candidate, "persistence.save-on-quit", result);
        validateBoolean(candidate, "persistence.save-on-disable", result);
        validateBoolean(candidate, "leaderboards.persist", result);
        validateBoolean(candidate, "achievements.broadcast", result);

        validateInteger(candidate, "persistence.flush-interval-seconds",
                MIN_FLUSH_SECONDS, MAX_FLUSH_SECONDS, result);
        validateInteger(candidate, "leaderboards.rebuild-interval-seconds",
                MIN_LEADERBOARD_SECONDS, MAX_LEADERBOARD_SECONDS, result);
        validateInteger(candidate, "leaderboards.size",
                MIN_LEADERBOARD_SIZE, MAX_LEADERBOARD_SIZE, result);

        if (candidate.contains("leaderboards.metrics")) {
            Object rawMetrics = candidate.get("leaderboards.metrics");
            if (!(rawMetrics instanceof List<?> list)) {
                result.error("[modules/stats.yml] leaderboards.metrics must be a list of metric names.");
            } else {
                for (Object entry : list) {
                    if (!(entry instanceof String s) || StatsMetric.parse(s).isEmpty()) {
                        result.error("[modules/stats.yml] leaderboards.metrics contains unsupported metric '"
                                + entry + "'. Allowed: " + StatsMetric.canonicalKeysCsv());
                    }
                }
            }
        }

        validateMessages(candidate, result);
        validateAchievements(candidate, result);
        return result;
    }

    private static void validateBoolean(YamlConfiguration yaml, String path, ValidationResult result) {
        if (yaml.contains(path) && !(yaml.get(path) instanceof Boolean)) {
            result.error("[modules/stats.yml] '" + path + "' must be a boolean (true/false).");
        }
    }

    private static void validateInteger(YamlConfiguration yaml, String path, long min, long max,
                                        ValidationResult result) {
        if (!yaml.contains(path)) {
            return;
        }
        Object raw = yaml.get(path);
        if (!(raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte)) {
            result.error("[modules/stats.yml] '" + path + "' must be an integer between " + min + " and " + max + ".");
            return;
        }
        long value = ((Number) raw).longValue();
        if (value < min || value > max) {
            result.error("[modules/stats.yml] '" + path + "' must be between " + min + " and " + max
                    + " (found " + value + ").");
        }
    }

    private static void validateMessages(YamlConfiguration yaml, ValidationResult result) {
        if (!yaml.contains("messages")) {
            return;
        }
        if (!yaml.isConfigurationSection("messages")) {
            result.error("[modules/stats.yml] 'messages' must be a YAML section.");
            return;
        }
        for (String key : List.of("achievement-unlocked", "achievement-broadcast",
                "player-not-found", "unknown-metric")) {
            String path = "messages." + key;
            if (!yaml.contains(path)) {
                continue;
            }
            Object raw = yaml.get(path);
            if (!(raw instanceof String text) || text.isBlank()) {
                result.error("[modules/stats.yml] '" + path + "' must be a non-empty string.");
            }
        }
    }

    private static void validateAchievements(YamlConfiguration yaml, ValidationResult result) {
        if (!yaml.contains("achievements")) {
            return;
        }
        if (!yaml.isConfigurationSection("achievements")) {
            result.error("[modules/stats.yml] 'achievements' must be a YAML section keyed by achievement id.");
            return;
        }
        ConfigurationSection root = yaml.getConfigurationSection("achievements");
        if (root == null) {
            return;
        }
        for (String id : root.getKeys(false)) {
            if ("broadcast".equals(id)) {
                continue;
            }
            if (!ACHIEVEMENT_ID.matcher(id).matches()) {
                result.error("[modules/stats.yml] Invalid achievement id '" + id
                        + "': use lowercase letters, digits, '-' or '_' (max 64 chars).");
                continue;
            }
            if (!root.isConfigurationSection(id)) {
                result.error("[modules/stats.yml] achievements." + id + " must be a section.");
                continue;
            }
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) {
                continue;
            }
            String title = sec.getString("title");
            if (title == null || title.isBlank()) {
                result.error("[modules/stats.yml] achievements." + id + ".title is required.");
            }
            if (!(sec.get("description") instanceof String description) || description.isBlank()) {
                result.error("[modules/stats.yml] achievements." + id + ".description must be a non-empty string.");
            }
            Object rawMetric = sec.get("metric");
            if (!(rawMetric instanceof String metric) || !StatsMetric.isSupportedStatKey(metric)) {
                result.error("[modules/stats.yml] achievements." + id + ".metric must be a supported stat key (found: "
                        + rawMetric + ").");
            }
            Object rawThreshold = sec.get("threshold");
            if (!(rawThreshold instanceof Integer || rawThreshold instanceof Long
                    || rawThreshold instanceof Short || rawThreshold instanceof Byte)) {
                result.error("[modules/stats.yml] achievements." + id + ".threshold must be a positive integer.");
            } else if (((Number) rawThreshold).longValue() < 1L) {
                result.error("[modules/stats.yml] achievements." + id + ".threshold must be at least 1.");
            }
            if (sec.contains("icon")) {
                Object rawIcon = sec.get("icon");
                if (!(rawIcon instanceof String icon) || resolveMaterial(icon) == null) {
                    result.error("[modules/stats.yml] achievements." + id + ".icon must be a valid Minecraft material (found: "
                            + rawIcon + ").");
                }
            }
        }
    }

    public List<String> metricsDescription() {
        List<String> names = new ArrayList<>();
        for (StatsMetric metric : leaderboardMetrics) {
            names.add(metric.key());
        }
        return names;
    }
}
