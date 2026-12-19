package dev.melondev.meloncore.api.service;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;

import java.util.OptionalInt;
import java.util.UUID;

public interface RestrictionService {

    boolean isItemBanned(Material material);

    OptionalInt itemLimit(Material material);

    boolean isEnchantmentBanned(Enchantment enchantment);

    OptionalInt enchantmentLimit(Enchantment enchantment);

    boolean isAfk(UUID playerId);

    void setAfk(Player player, boolean afk);
}
