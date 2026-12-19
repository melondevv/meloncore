package dev.melondev.meloncore.modules.combat;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bukkit/Paper event bridge for {@link CombatModule}. All actual state lives in the module and
 * its Folia-safe helpers; handlers only validate context and delegate.
 */
final class CombatListener implements Listener {

    private final CombatModule module;

    CombatListener(CombatModule module) {
        this.module = module;
    }

    private boolean isRestricted(Player player) {
        return player != null
                && module.isTagged(player.getUniqueId())
                && !module.isBypassed(player);
    }

    // ------------------------------------------------------------------
    // Damage, PvP protections, damage limiters, tagging
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        Entity victimEntity = event.getEntity();
        double incomingDamage = event.getDamage();
        double incomingFinal = event.getFinalDamage();

        if (event instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            Player attacker = resolveAttacker(damager);

            if (victimEntity instanceof Player victim && attacker != null && !attacker.equals(victim)) {
                if (!module.isPvpEnabled()) {
                    event.setCancelled(true);
                    return;
                }

                if (incomingDamage > 0.0 && incomingFinal > 0.0) {
                    CombatConfig config = module.config();
                    boolean attackerNewbie = module.isNewbieProtected(attacker);
                    boolean victimNewbie = module.isNewbieProtected(victim);
                    boolean attackerNaked = module.isNakedProtected(attacker);
                    boolean victimNaked = module.isNakedProtected(victim);

                    CombatProtectionPolicy.AttackResolution resolution = CombatProtectionPolicy.evaluateAttack(
                            attackerNewbie,
                            victimNewbie,
                            attackerNaked,
                            victimNaked,
                            config
                    );
                    if (resolution.dropNewbieForAttacker()) {
                        module.dropNewbieProtection(attacker);
                    }
                    if (resolution.dropNakedForAttacker()) {
                        module.dropNakedProtection(attacker);
                    }
                    if (resolution.cancelDamage()) {
                        event.setCancelled(true);
                        if (victimNewbie && config.tweaks().newbieProtection().blockIncomingPvp()) {
                            module.send(attacker, "newbie-protection", Map.of());
                        } else if (victimNaked && config.tweaks().nakedProtection().blockIncomingPvp()) {
                            module.send(attacker, "naked-protection", Map.of());
                        }
                        return;
                    }
                }
            }
        }

        if (event.isCancelled()) {
            return;
        }

        CombatConfig config = module.config();
        if (incomingDamage > 0.0
                && !CombatDamageRules.isUnscalable(event.getCause())
                && !CombatDamageRules.isGenericKillSource(event)) {
            CombatConfig.DamageKind kind = CombatDamageRules.classify(event);
            double current = event.getDamage();
            double adjusted = CombatDamageRules.adjust(current, event.getCause(), kind, config);
            if (Double.isFinite(adjusted) && Math.abs(adjusted - current) > 1.0e-9) {
                try {
                    event.setDamage(adjusted);
                } catch (RuntimeException ignored) {
                    // Certain custom damage events may not support base damage mutation
                }
            }
        }

        if (event instanceof EntityDamageByEntityEvent byEntity
                && incomingDamage > 0.0
                && incomingFinal > 0.0) {
            Player attacker = resolveAttacker(byEntity.getDamager());
            if (attacker == null) {
                return;
            }
            CombatConfig.TaggingConfig tagging = config.tagging();
            if (!tagging.enabled()) {
                return;
            }
            Entity victim = event.getEntity();
            String worldName = victim.getWorld() == null ? "" : victim.getWorld().getName();
            if (!tagging.isWorldAllowed(worldName)) {
                return;
            }
            Duration duration = tagging.duration();
            if (victim instanceof Player victimPlayer && !attacker.equals(victimPlayer)) {
                CombatTagService tags = module.tagService();
                if (tags == null) {
                    return;
                }
                tags.tag(attacker, victimPlayer.getUniqueId(), duration, "pvp");
                tags.tag(victimPlayer, attacker.getUniqueId(), duration, "pvp");
            } else if (!(victim instanceof Player)
                    && tagging.tagMobs()
                    && victim instanceof LivingEntity
                    && !(victim instanceof ArmorStand)) {
                CombatTagService tags = module.tagService();
                if (tags != null) {
                    tags.tag(attacker, null, duration, "mob");
                }
            }
        }
    }

    /**
     * Resolves direct players, projectile shooters (including tamed pet shooters), and tamed
     * pet owners as the responsible attacker.
     */
    static Player resolveAttacker(Entity damager) {
        return resolveAttacker(damager, 0);
    }

    private static Player resolveAttacker(Entity damager, int depth) {
        if (damager == null || depth > 4) {
            return null;
        }
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile) {
            try {
                Entity shooter = projectile.getShooter() instanceof Entity entity ? entity : null;
                Player resolved = resolveAttacker(shooter, depth + 1);
                if (resolved != null) {
                    return resolved;
                }
            } catch (Throwable ignored) {
                // Fall through to tameable check
            }
        }
        if (damager instanceof Tameable tameable && tameable.isTamed()) {
            try {
                AnimalTamer owner = tameable.getOwner();
                if (owner instanceof Player player) {
                    return player;
                }
                UUID ownerId = tameable.getOwnerUniqueId();
                if (ownerId != null && Bukkit.getServer() != null) {
                    return Bukkit.getPlayer(ownerId);
                }
            } catch (Throwable ignored) {
                // Malformed tameable data
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Combat logging
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        module.handleQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        module.handleJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (module.isCombatLogDeath(playerId)) {
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.setShouldDropExperience(false);
            event.setDroppedExp(0);
        }
        module.untag(playerId);
        module.clearSessionProtection(playerId);
        playKillSound(player);
    }

    private void playKillSound(Player player) {
        CombatConfig.KillSoundConfig soundConfig = module.config().tweaks().killSound();
        if (!soundConfig.enabled() || player == null || player.getWorld() == null) {
            return;
        }
        try {
            String key = soundConfig.soundKey().toLowerCase(Locale.ROOT);
            if (!key.contains(":")) {
                key = "minecraft:" + key;
            }
            NamespacedKey namespacedKey = NamespacedKey.fromString(key);
            if (namespacedKey == null) {
                return;
            }
            Sound sound = Registry.SOUNDS.get(namespacedKey);
            if (sound == null) {
                return;
            }
            player.getWorld().playSound(
                    player.getLocation(),
                    sound,
                    SoundCategory.PLAYERS,
                    soundConfig.volume(),
                    soundConfig.pitch()
            );
        } catch (Throwable ignored) {
            // Sound is cosmetic and registry lookup must never break death processing
        }
    }

    // ------------------------------------------------------------------
    // Combat restrictions
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        CombatConfig.RestrictionsConfig restrictions = module.config().restrictions();
        if (restrictions.isCommandBlocked(event.getMessage())) {
            event.setCancelled(true);
            module.send(player, "command-blocked", Map.of());
        }
    }

    @EventHandler
    public void onCommandSend(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        CombatConfig.RestrictionsConfig restrictions = module.config().restrictions();
        if (restrictions.commandMode() == CombatConfig.CommandMode.BLACKLIST && restrictions.commandList().isEmpty()) {
            return;
        }
        try {
            Iterator<String> iterator = event.getCommands().iterator();
            while (iterator.hasNext()) {
                String command = iterator.next();
                if (command != null && restrictions.isCommandBlocked("/" + command)) {
                    iterator.remove();
                }
            }
        } catch (UnsupportedOperationException ignored) {
            // Some implementations expose an immutable command collection
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        Material type = item.getType();
        CombatConfig.RestrictionsConfig restrictions = module.config().restrictions();

        if (restrictions.blockEnderPearls() && type == Material.ENDER_PEARL) {
            denyInteract(event, player, "restriction-ender-pearl");
            return;
        }
        if (restrictions.blockChorusFruit() && type == Material.CHORUS_FRUIT) {
            denyInteract(event, player, "restriction-chorus-fruit");
            return;
        }
        if (restrictions.blockElytra() && type == Material.FIREWORK_ROCKET && player.isGliding()) {
            denyInteract(event, player, "restriction-elytra");
            return;
        }
        if (restrictions.blockRiptide() && type == Material.TRIDENT
                && item.getEnchantmentLevel(Enchantment.RIPTIDE) > 0) {
            denyInteract(event, player, "restriction-riptide");
        }
    }

    private void denyInteract(PlayerInteractEvent event, Player player, String reasonKey) {
        event.setCancelled(true);
        event.setUseItemInHand(Event.Result.DENY);
        sendRestriction(player, reasonKey);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLaunchProjectile(PlayerLaunchProjectileEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        if (!module.config().restrictions().blockEnderPearls()) {
            return;
        }
        boolean enderPearl = event.getProjectile() instanceof EnderPearl
                || (event.getItemStack() != null && event.getItemStack().getType() == Material.ENDER_PEARL);
        if (enderPearl) {
            event.setCancelled(true);
            event.setShouldConsume(false);
            sendRestriction(player, "restriction-ender-pearl");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        if (module.config().restrictions().blockChorusFruit()
                && event.getItem() != null
                && event.getItem().getType() == Material.CHORUS_FRUIT) {
            event.setCancelled(true);
            sendRestriction(player, "restriction-chorus-fruit");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onToggleGlide(EntityToggleGlideEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!event.isGliding() || !isRestricted(player)) {
            return;
        }
        if (module.config().restrictions().blockElytra()) {
            event.setCancelled(true);
            sendRestriction(player, "restriction-elytra");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onToggleFlight(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (!event.isFlying() || !isRestricted(player)) {
            return;
        }
        if (module.config().restrictions().blockFlight()) {
            event.setCancelled(true);
            sendRestriction(player, "restriction-flight");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        if (module.config().restrictions().blockGamemodeChange()) {
            event.setCancelled(true);
            sendRestriction(player, "restriction-gamemode");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!isRestricted(player)) {
            return;
        }
        CombatConfig.RestrictionsConfig restrictions = module.config().restrictions();
        if (restrictions.blockPluginTeleports()
                && event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) {
            event.setCancelled(true);
            sendRestriction(player, "restriction-teleport");
            return;
        }
        if (restrictions.regionBarrier()) {
            Optional<RegionBarrierProvider> provider = module.regionBarrierProvider();
            if (provider.isPresent()) {
                boolean blocked;
                try {
                    blocked = provider.get().isBlocked(player, event.getFrom(), event.getTo());
                } catch (Throwable ex) {
                    if (module.context() != null) {
                        module.context().logger().warning("[MelonCore/Combat] RegionBarrierProvider failed: " + ex.getMessage());
                    }
                    blocked = false;
                }
                if (blocked) {
                    event.setCancelled(true);
                    sendRestriction(player, "restriction-teleport");
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onShieldDisable(PlayerShieldDisableEvent event) {
        int cooldown = module.config().tweaks().shieldDisableCooldownTicks();
        if (cooldown >= 0) {
            event.setCooldown(cooldown);
        }
    }

    private void sendRestriction(Player player, String reasonKey) {
        String restriction = module.config().message(reasonKey);
        module.send(player, "command-blocked-specific", Map.of("restriction", restriction));
    }
}
