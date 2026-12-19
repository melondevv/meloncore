package dev.melondev.meloncore.plugin.menu;

import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.function.Consumer;

/**
 * Single searchable player action entry shared by player categories and the search results menu.
 */
record PlayerActionEntry(
        String categoryId,
        String label,
        String description,
        Material icon,
        Consumer<Player> action
) {
}
