package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pure YAML (de)serialization helpers for the {@code stats.*} and {@code achievements.*}
 * sections of {@code players/<uuid>.yml}.
 */
final class StatsYaml {

    static final String STATS_SECTION = "stats";
    static final String ACHIEVEMENTS_SECTION = "achievements";
    static final String UNLOCKED_PATH = ACHIEVEMENTS_SECTION + ".unlocked";

    private StatsYaml() {}

    static PlayerStatsSnapshot snapshotFromYaml(UUID playerId, YamlConfiguration yaml) {
        String name = PlayerStatsState.sanitizeName(yaml.getString(STATS_SECTION + ".last-known-name", "Unknown"));
        long kills = Math.max(0L, yaml.getLong(STATS_SECTION + ".kills", 0L));
        long deaths = Math.max(0L, yaml.getLong(STATS_SECTION + ".deaths", 0L));
        long currentStreak = Math.max(0L, yaml.getLong(STATS_SECTION + ".current-streak", 0L));
        long bestStreak = Math.max(currentStreak, Math.max(0L, yaml.getLong(STATS_SECTION + ".best-streak", 0L)));
        long mobKills = Math.max(0L, yaml.getLong(STATS_SECTION + ".mob-kills", 0L));
        long blocksBroken = Math.max(0L, yaml.getLong(STATS_SECTION + ".blocks-broken", 0L));
        long blocksPlaced = Math.max(0L, yaml.getLong(STATS_SECTION + ".blocks-placed", 0L));
        long playtimeSeconds = Math.max(0L, yaml.getLong(STATS_SECTION + ".playtime-seconds", 0L));
        Set<String> unlocked = new LinkedHashSet<>(cleanUnlocked(yaml.getStringList(UNLOCKED_PATH)));
        return new PlayerStatsSnapshot(
                playerId,
                name,
                kills,
                deaths,
                currentStreak,
                bestStreak,
                mobKills,
                blocksBroken,
                blocksPlaced,
                playtimeSeconds,
                unlocked
        );
    }

    static PlayerStatsState loadState(UUID playerId, YamlConfiguration yaml, String fallbackName) {
        PlayerStatsSnapshot snapshot = snapshotFromYaml(playerId, yaml);
        String resolvedName = snapshot.lastKnownName().equals("Unknown") && fallbackName != null
                && !fallbackName.isBlank()
                ? fallbackName.trim()
                : snapshot.lastKnownName();
        PlayerStatsState state = new PlayerStatsState(playerId, resolvedName, snapshot.playtimeSeconds());
        state.seedLoadedValues(
                snapshot.kills(),
                snapshot.deaths(),
                snapshot.currentKillStreak(),
                snapshot.bestKillStreak(),
                snapshot.mobKills(),
                snapshot.blocksBroken(),
                snapshot.blocksPlaced(),
                snapshot.unlockedAchievements()
        );
        return state;
    }

    static void writeSnapshot(YamlConfiguration yaml, PlayerStatsSnapshot snapshot) {
        yaml.set(STATS_SECTION + ".kills", snapshot.kills());
        yaml.set(STATS_SECTION + ".deaths", snapshot.deaths());
        yaml.set(STATS_SECTION + ".current-streak", snapshot.currentKillStreak());
        yaml.set(STATS_SECTION + ".best-streak", snapshot.bestKillStreak());
        yaml.set(STATS_SECTION + ".mob-kills", snapshot.mobKills());
        yaml.set(STATS_SECTION + ".blocks-broken", snapshot.blocksBroken());
        yaml.set(STATS_SECTION + ".blocks-placed", snapshot.blocksPlaced());
        yaml.set(STATS_SECTION + ".playtime-seconds", snapshot.playtimeSeconds());
        yaml.set(STATS_SECTION + ".last-known-name", snapshot.lastKnownName());
        List<String> unlocked = new ArrayList<>(snapshot.unlockedAchievements());
        unlocked.sort(String::compareTo);
        yaml.set(UNLOCKED_PATH, unlocked);
    }

    static boolean hasStatsData(YamlConfiguration yaml) {
        return yaml != null && yaml.isConfigurationSection(STATS_SECTION);
    }

    static boolean readStatsSectionPresence(YamlConfiguration yaml) {
        if (yaml == null) {
            return false;
        }
        ConfigurationSection section = yaml.getConfigurationSection(STATS_SECTION);
        return section != null && !section.getKeys(false).isEmpty();
    }

    private static List<String> cleanUnlocked(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String id : raw) {
            if (id != null && !id.isBlank() && !out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }
}
