package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.api.model.KitSummary;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable kit template. Item stacks are deep-cloned on construction and on every
 * access so the stored template can never be mutated by claiming or editing callers.
 */
public record KitDefinition(
        String id,
        String displayName,
        String iconMaterial,
        long cooldownSeconds,
        boolean permissionRequired,
        List<ItemStack> items
) {

    public KitDefinition {
        Objects.requireNonNull(id, "id");
        id = KitId.normalize(id).orElseThrow(() -> new IllegalArgumentException("Invalid kit id"));
        displayName = (displayName == null || displayName.isBlank()) ? defaultDisplayName(id) : displayName.trim();
        iconMaterial = KitSettings.sanitizeIcon(iconMaterial);
        cooldownSeconds = Math.max(0L, Math.min(cooldownSeconds, KitSettings.MAX_COOLDOWN_SECONDS));

        List<ItemStack> copy = new ArrayList<>();
        if (items != null) {
            for (ItemStack item : items) {
                if (item != null && !item.getType().isAir()) {
                    copy.add(item.clone());
                }
            }
        }
        items = List.copyOf(copy);
    }

    /**
     * Returns defensive clones of every template item.
     */
    @Override
    public List<ItemStack> items() {
        List<ItemStack> clones = new ArrayList<>(items.size());
        for (ItemStack item : items) {
            clones.add(item.clone());
        }
        return List.copyOf(clones);
    }

    public int itemCount() {
        return items.size();
    }

    public Duration cooldown() {
        return Duration.ofSeconds(cooldownSeconds);
    }

    public String permissionNode() {
        return "meloncore.kit." + id;
    }

    public KitSummary toSummary() {
        return new KitSummary(id, displayName, iconMaterial, cooldown(), permissionRequired, itemCount());
    }

    public KitDefinition withItems(List<ItemStack> newItems) {
        return new KitDefinition(id, displayName, iconMaterial, cooldownSeconds, permissionRequired, newItems);
    }

    public static String defaultDisplayName(String id) {
        if (id == null || id.isBlank()) {
            return "Kit";
        }
        String[] parts = id.split("-");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                builder.append(part.substring(1));
            }
        }
        return builder.length() == 0 ? id : builder.toString();
    }
}
