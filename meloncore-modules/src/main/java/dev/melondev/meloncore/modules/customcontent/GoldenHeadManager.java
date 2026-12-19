package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Golden head item factory, PvP drop roller, consumption cooldown gate and entity-thread
 * potion effect application.
 */
public class GoldenHeadManager {

    public static final NamespacedKey GOLDEN_HEAD_KEY = new NamespacedKey("meloncore", "golden_head");

    public enum ConsumeResult { CONSUMED, ON_COOLDOWN, INVALID }

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private final PlatformScheduler scheduler;
    private final GoldenHeadCooldowns cooldowns;
    private volatile CustomContentSettings settings;

    public GoldenHeadManager(PlatformScheduler scheduler, GoldenHeadCooldowns cooldowns, CustomContentSettings settings) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.cooldowns = Objects.requireNonNull(cooldowns, "cooldowns");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    public void updateSettings(CustomContentSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    public static ItemStack createGoldenHeadStack(int amount) {
        int safeAmount = Math.max(1, Math.min(64, amount));
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD, safeAmount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(component("<gradient:#FDE047:#F59E0B><bold>Golden Head</bold></gradient>"));
            meta.lore(List.of(
                    component("<#9CA3AF>A rare trophy claimed in PvP combat."),
                    component("<#E5E7EB>Right-click to consume.")
            ));
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(GOLDEN_HEAD_KEY, PersistentDataType.BYTE, (byte) 1);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack createGoldenHead(int amount) {
        return createGoldenHeadStack(amount);
    }

    public static boolean isGoldenHead(ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        Byte tag = meta.getPersistentDataContainer().get(GOLDEN_HEAD_KEY, PersistentDataType.BYTE);
        return tag != null && tag == (byte) 1;
    }

    public long remainingCooldownMillis(UUID playerId) {
        return cooldowns.remainingMillis(playerId);
    }

    public boolean isOnCooldown(UUID playerId) {
        return cooldowns.isOnCooldown(playerId);
    }

    public void clearCooldown(UUID playerId) {
        cooldowns.clear(playerId);
    }

    public void clearAllCooldowns() {
        cooldowns.clearAll();
    }

    public ConsumeResult consume(Player player, EquipmentSlot hand, ItemStack item) {
        Objects.requireNonNull(player, "player");
        if (!isGoldenHead(item)) {
            return ConsumeResult.INVALID;
        }
        UUID playerId = player.getUniqueId();
        if (cooldowns.isOnCooldown(playerId)) {
            return ConsumeResult.ON_COOLDOWN;
        }
        CustomContentSettings active = settings;
        cooldowns.mark(playerId, active.goldenHeadCooldownSeconds() * 1000L);

        int newAmount = item.getAmount() - 1;
        EquipmentSlot effectiveHand = hand == null ? EquipmentSlot.HAND : hand;
        if (newAmount <= 0) {
            if (effectiveHand == EquipmentSlot.OFF_HAND) {
                player.getInventory().setItemInOffHand(null);
            } else {
                player.getInventory().setItemInMainHand(null);
            }
        } else {
            item.setAmount(newAmount);
        }

        scheduler.runEntity(player, () -> applyEffects(player, active));
        return ConsumeResult.CONSUMED;
    }

    private void applyEffects(Player player, CustomContentSettings active) {
        applyEffect(player, PotionEffectType.REGENERATION,
                active.goldenHeadRegenDurationSeconds(), active.goldenHeadRegenAmplifier());
        applyEffect(player, PotionEffectType.ABSORPTION,
                active.goldenHeadAbsorptionDurationSeconds(), active.goldenHeadAbsorptionAmplifier());
        applyEffect(player, PotionEffectType.SPEED,
                active.goldenHeadSpeedDurationSeconds(), active.goldenHeadSpeedAmplifier());
    }

    private static void applyEffect(Player player, PotionEffectType type, int durationSeconds, int amplifier) {
        if (durationSeconds <= 0) {
            return;
        }
        int ticks = Math.min(Integer.MAX_VALUE - 1, durationSeconds * 20);
        player.addPotionEffect(new PotionEffect(type, ticks, Math.max(0, amplifier), true, true, true));
    }

    /**
     * Rolls the configured PvP drop chance for a player kill.
     */
    public boolean shouldDropOnKill(Player victim, Player killer) {
        if (victim == null || killer == null) {
            return false;
        }
        if (killer.getUniqueId().equals(victim.getUniqueId())) {
            return false;
        }
        double chance = settings.goldenHeadDropChance();
        if (chance <= 0.0D) {
            return false;
        }
        if (chance >= 1.0D) {
            return true;
        }
        return ThreadLocalRandom.current().nextDouble() < chance;
    }

    private static Component component(String miniMessageText) {
        return MINI_MESSAGE.deserialize(miniMessageText)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
