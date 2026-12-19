package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.ModuleContext;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Custom MiniMessage death messages with invisible-name privacy and configurable death effects.
 */
final class DeathListener implements Listener {

    private final RestrictionsModule module;

    DeathListener(RestrictionsModule module) {
        this.module = module;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        RestrictionsConfig cfg = module.config();
        if (!cfg.deaths().enabled()) {
            return;
        }
        Player victim = event.getEntity();
        RestrictionsConfig.DeathSettings settings = cfg.deaths();
        boolean hideNames = settings.hideInvisibleNames();
        String hiddenName = settings.hiddenName();

        DeathContext context = resolveContext(victim);
        String victimName = hideNames && isInvisible(victim) ? hiddenName : victim.getName();
        String attackerName = context.attackerName;
        if (hideNames && context.attackerInvisible) {
            attackerName = hiddenName;
        }

        if (settings.customMessages()) {
            String template = cfg.deathMessage(context.category, null);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("victim", victimName == null ? "" : victimName);
            placeholders.put("attacker", attackerName == null ? "" : attackerName);
            placeholders.put("weapon", context.weapon);
            placeholders.put("cause", context.cause);
            MessageService messages = module.messageService();
            if (messages != null && template != null) {
                try {
                    Component rendered = messages.parse(template, placeholders);
                    if (rendered != null) {
                        event.deathMessage(rendered);
                    }
                } catch (Throwable ignored) {
                    // Keep vanilla death message on parse failure
                }
            }
        }

        World world = victim.getWorld();
        if (world != null) {
            Location location = victim.getLocation();
            if (settings.soundEnabled() && settings.sound() != null) {
                world.playSound(location, settings.sound(), settings.soundVolume(), settings.soundPitch());
            }
            if (settings.particleEnabled() && settings.particle() != null) {
                world.spawnParticle(settings.particle(), location.clone().add(0.0, 1.0, 0.0),
                        settings.particleCount(), 0.3, 0.5, 0.3);
            }
        }

        if (cfg.drops().immortalDeathDrops() && event.getDrops() != null && !event.getDrops().isEmpty()) {
            List<ItemStack> drops = new ArrayList<>();
            for (ItemStack drop : event.getDrops()) {
                if (drop != null) {
                    try {
                        drops.add(drop.clone());
                    } catch (Throwable ignored) {
                        drops.add(drop);
                    }
                }
            }
            if (!drops.isEmpty()) {
                ModuleContext context1 = module.context();
                Location deathLocation = victim.getLocation().clone();
                if (context1 != null && context1.scheduler() != null) {
                    try {
                        context1.scheduler().runEntityDelayed(victim,
                                () -> module.tagDeathDrops(deathLocation, drops), null, 1L);
                    } catch (Throwable ignored) {
                        // Scheduling failure must not affect death processing
                    }
                }
            }
        }
    }

    private DeathContext resolveContext(Player victim) {
        String category = "default";
        String attackerName = "the environment";
        String weapon = "bare hands";
        boolean attackerInvisible = false;
        String cause = "unknown";

        EntityDamageEvent last = victim.getLastDamageCause();
        if (last != null) {
            cause = last.getCause().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }
        if (last instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
                damager = shooter;
            }
            if (damager instanceof Player attacker) {
                category = "by-player";
                attackerName = attacker.getName();
                attackerInvisible = isInvisible(attacker);
                weapon = weaponName(attacker);
            } else if (damager instanceof LivingEntity mob) {
                category = "by-mob";
                String name = mob.getName();
                if (name == null || name.isBlank()) {
                    name = mob.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
                }
                attackerName = name;
                attackerInvisible = isInvisible(mob);
            } else if (damager != null) {
                category = "environmental";
            } else {
                category = "environmental";
            }
        } else if (last != null) {
            category = "environmental";
        }
        return new DeathContext(category, attackerName, weapon, attackerInvisible, cause);
    }

    private static String weaponName(Player player) {
        try {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null || hand.getType() == Material.AIR) {
                return "bare hands";
            }
            return RestrictionsModule.prettyName(hand.getType());
        } catch (Throwable ignored) {
            return "bare hands";
        }
    }

    private static boolean isInvisible(LivingEntity entity) {
        try {
            return entity.isInvisible() || entity.hasPotionEffect(PotionEffectType.INVISIBILITY);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private record DeathContext(String category, String attackerName, String weapon,
                                boolean attackerInvisible, String cause) {
    }
}
