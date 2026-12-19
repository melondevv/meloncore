package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import org.bukkit.Material;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Supported leaderboard metrics and their mapping onto a {@link PlayerStatsSnapshot}.
 * Ranking metric keys are canonical kebab-case strings; a small set of aliases is
 * accepted on commands/config for convenience.
 */
public enum StatsMetric {
    KILLS("kills", "Kills", Material.IRON_SWORD, false),
    DEATHS("deaths", "Deaths", Material.SKELETON_SKULL, false),
    KDR("kdr", "KDR", Material.COMPASS, true),
    BEST_STREAK("best-streak", "Best Streak", Material.BLAZE_POWDER, false),
    MOB_KILLS("mob-kills", "Mob Kills", Material.BOW, false),
    BLOCKS_BROKEN("blocks-broken", "Blocks Broken", Material.DIAMOND_PICKAXE, false),
    BLOCKS_PLACED("blocks-placed", "Blocks Placed", Material.BRICKS, false),
    PLAYTIME("playtime", "Playtime", Material.CLOCK, false);

    private final String key;
    private final String displayName;
    private final Material icon;
    private final boolean decimal;

    StatsMetric(String key, String displayName, Material icon, boolean decimal) {
        this.key = key;
        this.displayName = displayName;
        this.icon = icon;
        this.decimal = decimal;
    }

    public String key() {
        return key;
    }

    public String displayName() {
        return displayName;
    }

    public Material icon() {
        return icon;
    }

    public boolean decimal() {
        return decimal;
    }

    public double extract(PlayerStatsSnapshot snapshot) {
        return switch (this) {
            case KILLS -> snapshot.kills();
            case DEATHS -> snapshot.deaths();
            case KDR -> snapshot.kdr();
            case BEST_STREAK -> snapshot.bestKillStreak();
            case MOB_KILLS -> snapshot.mobKills();
            case BLOCKS_BROKEN -> snapshot.blocksBroken();
            case BLOCKS_PLACED -> snapshot.blocksPlaced();
            case PLAYTIME -> snapshot.playtimeSeconds();
        };
    }

    public static Optional<StatsMetric> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return switch (normalized) {
            case "kills", "kill" -> Optional.of(KILLS);
            case "deaths", "death" -> Optional.of(DEATHS);
            case "kdr", "kd", "kill-death-ratio" -> Optional.of(KDR);
            case "best-streak", "streak", "beststreak" -> Optional.of(BEST_STREAK);
            case "mob-kills", "mobkills", "mobs" -> Optional.of(MOB_KILLS);
            case "blocks-broken", "blocksbroken", "mined" -> Optional.of(BLOCKS_BROKEN);
            case "blocks-placed", "blocksplaced", "placed" -> Optional.of(BLOCKS_PLACED);
            case "playtime", "playtime-seconds", "play-time", "time" -> Optional.of(PLAYTIME);
            default -> Optional.empty();
        };
    }

    public static List<String> canonicalKeys() {
        return Arrays.stream(values()).map(StatsMetric::key).toList();
    }

    public static String canonicalKeysCsv() {
        return Arrays.stream(values()).map(StatsMetric::key).collect(Collectors.joining(", "));
    }

    /**
     * Resolves an arbitrary stats key (as used in achievement definitions) against a snapshot.
     * Supports canonical stat fields including {@code deaths}, {@code current-streak},
     * {@code leaderboard metrics} and both {@code playtime} / {@code playtime-seconds}.
     */
    public static OptionalDoubleValue resolveStatValue(PlayerStatsSnapshot snapshot, String rawMetric) {
        if (snapshot == null || rawMetric == null) {
            return OptionalDoubleValue.empty();
        }
        String normalized = rawMetric.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return switch (normalized) {
            case "kills", "kill" -> OptionalDoubleValue.of(snapshot.kills());
            case "deaths", "death" -> OptionalDoubleValue.of(snapshot.deaths());
            case "current-streak", "currentstreak", "streak" -> OptionalDoubleValue.of(snapshot.currentKillStreak());
            case "best-streak", "beststreak" -> OptionalDoubleValue.of(snapshot.bestKillStreak());
            case "kdr", "kd", "kill-death-ratio" -> OptionalDoubleValue.of(snapshot.kdr());
            case "mob-kills", "mobkills", "mobs" -> OptionalDoubleValue.of(snapshot.mobKills());
            case "blocks-broken", "blocksbroken", "mined" -> OptionalDoubleValue.of(snapshot.blocksBroken());
            case "blocks-placed", "blocksplaced", "placed" -> OptionalDoubleValue.of(snapshot.blocksPlaced());
            case "playtime", "playtime-seconds", "play-time", "time" -> OptionalDoubleValue.of(snapshot.playtimeSeconds());
            default -> OptionalDoubleValue.empty();
        };
    }

    public static boolean isSupportedStatKey(String rawMetric) {
        if (rawMetric == null) {
            return false;
        }
        String normalized = rawMetric.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return switch (normalized) {
            case "kills", "kill", "deaths", "death", "current-streak", "currentstreak", "streak",
                 "best-streak", "beststreak", "kdr", "kd", "kill-death-ratio", "mob-kills", "mobkills",
                 "mobs", "blocks-broken", "blocksbroken", "mined", "blocks-placed", "blocksplaced",
                 "placed", "playtime", "playtime-seconds", "play-time", "time" -> true;
            default -> false;
        };
    }

    /**
     * Tiny primitive optional to avoid OptionalDouble boxing in hot ranking/achievement paths.
     */
    public record OptionalDoubleValue(double value, boolean present) {
        static OptionalDoubleValue of(double value) {
            return new OptionalDoubleValue(value, true);
        }

        static OptionalDoubleValue empty() {
            return new OptionalDoubleValue(Double.NaN, false);
        }
    }
}
