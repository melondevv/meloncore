package dev.melondev.meloncore.api.service;

import org.bukkit.inventory.ItemStack;

import java.util.Optional;
import java.util.Set;

public interface CustomContentService {

    Set<String> customItemIds();

    Optional<ItemStack> createCustomItem(String id, int amount);

    Optional<String> identifyCustomItem(ItemStack item);

    ItemStack createGoldenHead(int amount);

    Set<String> altarIds();

    boolean isOneCraftClaimed(String itemId);
}
