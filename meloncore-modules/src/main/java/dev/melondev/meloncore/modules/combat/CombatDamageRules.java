package dev.melondev.meloncore.modules.combat;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.Locale;

/**
 * Pure damage limiter and multiplier rules. Never scales {@code /kill}, {@code VOID}, or
 * suicide damage regardless of configuration.
 */
public final class CombatDamageRules {

    private CombatDamageRules() {}

    public static CombatConfig.DamageKind classify(EntityDamageEvent event) {
        if (event == null) {
            return null;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        Entity damager = null;
        if (event instanceof EntityDamageByEntityEvent byEntity) {
            damager = byEntity.getDamager();
        }
        Entity direct = null;
        Entity causing = null;
        String damageTypeKey = "";
        try {
            DamageSource source = event.getDamageSource();
            if (source != null) {
                direct = source.getDirectEntity();
                causing = source.getCausingEntity();
                DamageType type = source.getDamageType();
                NamespacedKey key = type == null ? null : type.getKey();
                if (key != null) {
                    damageTypeKey = (key.getNamespace() + ":" + key.getKey()).toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {
            // Defensive against mocked or unusual damage sources
        }

        if (damageTypeKey.contains("mace")) {
            return CombatConfig.DamageKind.MACE;
        }
        if (isEnderCrystal(direct) || isEnderCrystal(causing) || isEnderCrystal(damager)) {
            return CombatConfig.DamageKind.CRYSTAL;
        }
        if (isExplosiveMinecart(direct) || isExplosiveMinecart(causing) || isExplosiveMinecart(damager)) {
            return CombatConfig.DamageKind.TNT_MINECART;
        }
        if (damageTypeKey.contains("arrow")) {
            return CombatConfig.DamageKind.ARROW;
        }
        if (damager instanceof Player attacker) {
            Material hand = attacker.getInventory() == null
                    ? null
                    : attacker.getInventory().getItemInMainHand().getType();
            if (hand == Material.MACE
                    && (cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    || cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK)) {
                return CombatConfig.DamageKind.MACE;
            }
        }
        if (cause == EntityDamageEvent.DamageCause.FALL) {
            return CombatConfig.DamageKind.FALL;
        }
        if (cause == EntityDamageEvent.DamageCause.PROJECTILE) {
            if (damager instanceof AbstractArrow arrow && !(arrow instanceof Trident)) {
                return CombatConfig.DamageKind.ARROW;
            }
            if (damager instanceof Projectile projectile && !(projectile instanceof Trident)) {
                return CombatConfig.DamageKind.ARROW;
            }
        }
        return null;
    }

    /**
     * Applies configured per-cause multiplier followed by category cap. Unscalable causes
     * ({@code VOID}, {@code KILL}, {@code SUICIDE}, and generic kill damage types) are returned verbatim.
     */
    public static double adjust(
            double baseDamage,
            EntityDamageEvent.DamageCause cause,
            CombatConfig.DamageKind kind,
            CombatConfig config
    ) {
        if (config == null || !Double.isFinite(baseDamage) || baseDamage <= 0.0) {
            return baseDamage;
        }
        if (isUnscalable(cause)) {
            return baseDamage;
        }
        CombatConfig.DamageConfig damage = config.tweaks().damage();
        double result = baseDamage;
        double multiplier = damage.multiplier(cause == null ? null : cause.name());
        if (Double.isFinite(multiplier) && multiplier >= 0.0) {
            result = result * multiplier;
        }
        if (kind != null) {
            double cap = damage.cap(kind);
            if (cap > 0.0) {
                result = Math.min(result, cap);
            }
        }
        if (!Double.isFinite(result) || result < 0.0) {
            return 0.0;
        }
        return result;
    }

    public static boolean isUnscalable(EntityDamageEvent.DamageCause cause) {
        return cause == EntityDamageEvent.DamageCause.VOID
                || cause == EntityDamageEvent.DamageCause.KILL
                || cause == EntityDamageEvent.DamageCause.SUICIDE;
    }

    public static boolean isGenericKillSource(EntityDamageEvent event) {
        if (event == null) {
            return false;
        }
        try {
            DamageSource source = event.getDamageSource();
            if (source == null) {
                return false;
            }
            DamageType type = source.getDamageType();
            NamespacedKey key = type == null ? null : type.getKey();
            if (key == null) {
                return false;
            }
            String path = key.getKey().toLowerCase(Locale.ROOT);
            return path.contains("generic_kill") || path.contains("out_of_world");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isEnderCrystal(Entity entity) {
        return entity instanceof EnderCrystal;
    }

    private static boolean isExplosiveMinecart(Entity entity) {
        return entity instanceof ExplosiveMinecart;
    }
}
