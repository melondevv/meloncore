package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Mutable, thread-safe per-online-player statistics accumulator. All mutations are
 * in-memory only; persistence happens exclusively through batched async flushes.
 */
final class PlayerStatsState {

    record CapturedSnapshot(PlayerStatsSnapshot snapshot, long revision) {}

    private final UUID playerId;
    private String lastKnownName;
    private long kills;
    private long deaths;
    private long currentKillStreak;
    private long bestKillStreak;
    private long mobKills;
    private long blocksBroken;
    private long blocksPlaced;
    private long playtimeMillis;
    private long playtimeAnchorMillis;
    private boolean playtimeTracking;
    private final Set<String> unlockedAchievements = new LinkedHashSet<>();
    private long revision;
    private long persistedRevision;

    PlayerStatsState(UUID playerId, String lastKnownName, long playtimeSeconds) {
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.lastKnownName = sanitizeName(lastKnownName);
        this.playtimeMillis = Math.max(0L, playtimeSeconds) * 1000L;
    }

    UUID playerId() {
        return playerId;
    }

    static String sanitizeName(String name) {
        if (name == null || name.isBlank()) {
            return "Unknown";
        }
        return name.trim();
    }

    synchronized String lastKnownName() {
        return lastKnownName;
    }

    synchronized boolean updateName(String name) {
        String clean = sanitizeName(name);
        if (clean.equals(lastKnownName)) {
            return false;
        }
        this.lastKnownName = clean;
        revision++;
        return true;
    }

    synchronized void seedLoadedValues(long kills, long deaths, long currentStreak, long bestStreak,
                                       long mobKills, long blocksBroken, long blocksPlaced,
                                       Set<String> unlocked) {
        this.kills = Math.max(0L, kills);
        this.deaths = Math.max(0L, deaths);
        this.currentKillStreak = Math.max(0L, currentStreak);
        this.bestKillStreak = Math.max(this.currentKillStreak, Math.max(0L, bestStreak));
        this.mobKills = Math.max(0L, mobKills);
        this.blocksBroken = Math.max(0L, blocksBroken);
        this.blocksPlaced = Math.max(0L, blocksPlaced);
        this.unlockedAchievements.clear();
        if (unlocked != null) {
            for (String id : unlocked) {
                if (id != null && !id.isBlank()) {
                    this.unlockedAchievements.add(id);
                }
            }
        }
        this.revision = 0L;
        this.persistedRevision = 0L;
    }

    synchronized void resumePlaytime(long nowMillis) {
        this.playtimeAnchorMillis = nowMillis;
        this.playtimeTracking = true;
    }

    synchronized void pausePlaytime(long nowMillis) {
        accountPlaytimeLocked(nowMillis);
        this.playtimeTracking = false;
    }

    /**
     * Credits elapsed playtime up to {@code nowMillis}. Increments revision only when the
     * observable whole-second playtime changes.
     */
    synchronized boolean accountPlaytime(long nowMillis) {
        if (!playtimeTracking) {
            return false;
        }
        return accountPlaytimeLocked(nowMillis);
    }

    private boolean accountPlaytimeLocked(long nowMillis) {
        if (!playtimeTracking) {
            return false;
        }
        long delta = nowMillis - playtimeAnchorMillis;
        playtimeAnchorMillis = nowMillis;
        if (delta <= 0L) {
            return false;
        }
        long oldSeconds = playtimeMillis / 1000L;
        playtimeMillis += delta;
        if (playtimeMillis / 1000L != oldSeconds) {
            revision++;
            return true;
        }
        return false;
    }

    synchronized void recordKill() {
        kills++;
        currentKillStreak++;
        if (currentKillStreak > bestKillStreak) {
            bestKillStreak = currentKillStreak;
        }
        revision++;
    }

    synchronized void recordDeath() {
        deaths++;
        currentKillStreak = 0L;
        revision++;
    }

    synchronized void recordMobKill() {
        mobKills++;
        revision++;
    }

    synchronized void recordBlockBreak() {
        blocksBroken++;
        revision++;
    }

    synchronized void recordBlockPlace() {
        blocksPlaced++;
        revision++;
    }

    synchronized boolean unlockAchievement(String achievementId) {
        if (achievementId == null || achievementId.isBlank()) {
            return false;
        }
        if (!unlockedAchievements.add(achievementId)) {
            return false;
        }
        revision++;
        return true;
    }

    synchronized boolean hasAchievement(String achievementId) {
        return unlockedAchievements.contains(achievementId);
    }

    synchronized Set<String> unlockedAchievements() {
        return Set.copyOf(unlockedAchievements);
    }

    synchronized boolean isDirty() {
        return revision > persistedRevision;
    }

    synchronized long revision() {
        return revision;
    }

    synchronized void markPersisted(long capturedRevision) {
        if (capturedRevision > persistedRevision) {
            persistedRevision = capturedRevision;
        }
    }

    synchronized PlayerStatsSnapshot snapshot(long nowMillis) {
        long livePlaytime = playtimeMillis;
        if (playtimeTracking && nowMillis > playtimeAnchorMillis) {
            livePlaytime += (nowMillis - playtimeAnchorMillis);
        }
        return new PlayerStatsSnapshot(
                playerId,
                lastKnownName,
                kills,
                deaths,
                currentKillStreak,
                bestKillStreak,
                mobKills,
                blocksBroken,
                blocksPlaced,
                Math.max(0L, livePlaytime) / 1000L,
                unlockedAchievements
        );
    }

    synchronized CapturedSnapshot capture(long nowMillis) {
        return new CapturedSnapshot(snapshot(nowMillis), revision);
    }
}
