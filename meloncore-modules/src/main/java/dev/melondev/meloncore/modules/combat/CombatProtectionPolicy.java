package dev.melondev.meloncore.modules.combat;

import java.util.UUID;

/**
 * Pure newbie/naked protection decisions plus the transient drop-on-attack tracker result.
 * <p>
 * Newbie protection is derived from {@code Player#getFirstPlayed()} and a configured duration.
 * Both protections drop immediately when the protected player attacks another player, even when
 * the attack itself is blocked by the opponent's separate protection.
 */
public final class CombatProtectionPolicy {

    private CombatProtectionPolicy() {}

    public record AttackResolution(
            boolean dropNewbieForAttacker,
            boolean dropNakedForAttacker,
            boolean cancelDamage
    ) {}

    /**
     * @param enabled          whether newbie protection is on
     * @param firstPlayedMillis player's first-played timestamp ({@code <= 0} means unavailable)
     * @param nowMillis        current epoch millis
     * @param durationMillis   configured protection window
     * @param dropped          whether this player already lost protection by attacking
     */
    public static boolean isNewbieProtected(
            boolean enabled,
            long firstPlayedMillis,
            long nowMillis,
            long durationMillis,
            boolean dropped
    ) {
        if (!enabled || dropped || firstPlayedMillis <= 0L || durationMillis <= 0L) {
            return false;
        }
        if (nowMillis < firstPlayedMillis) {
            return true;
        }
        return nowMillis - firstPlayedMillis < durationMillis;
    }

    public static boolean shouldDropNewbieOnAttack(boolean currentlyProtected, boolean dropOnAttack) {
        return currentlyProtected && dropOnAttack;
    }

    public static boolean isNakedProtected(boolean enabled, boolean dropped, boolean wearingAnyArmor) {
        return enabled && !dropped && !wearingAnyArmor;
    }

    public static boolean shouldDropNakedOnAttack(boolean currentlyProtected, boolean dropOnAttack) {
        return currentlyProtected && dropOnAttack;
    }

    /**
     * Resolves one player-vs-player attack against both attacker's and victim's protection states.
     */
    public static AttackResolution evaluateAttack(
            boolean attackerNewbieProtected,
            boolean victimNewbieProtected,
            boolean attackerNakedProtected,
            boolean victimNakedProtected,
            CombatConfig config
    ) {
        boolean dropNewbie = shouldDropNewbieOnAttack(
                attackerNewbieProtected, config.tweaks().newbieProtection().dropOnAttack());
        boolean dropNaked = shouldDropNakedOnAttack(
                attackerNakedProtected, config.tweaks().nakedProtection().dropOnAttack());
        boolean cancel = (victimNewbieProtected && config.tweaks().newbieProtection().blockIncomingPvp())
                || (victimNakedProtected && config.tweaks().nakedProtection().blockIncomingPvp());
        return new AttackResolution(dropNewbie, dropNaked, cancel);
    }

    /** Utility for callers passing plain UUID keys. */
    public static boolean wasDropped(UUID playerId, java.util.Set<UUID> dropped) {
        return playerId != null && dropped != null && dropped.contains(playerId);
    }
}
