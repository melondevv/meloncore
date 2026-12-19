package dev.melondev.meloncore.modules.customcontent;

import org.bukkit.Material;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable custom item template persisted in {@code data/custom-items.yml}.
 */
public record CustomItemDefinition(
        String id,
        Material material,
        String displayName,
        List<String> lore,
        boolean glow,
        boolean unbreakable,
        Integer customModelData,
        Map<String, Integer> enchantments
) {

    public CustomItemDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(material, "material");
        displayName = displayName == null || displayName.isBlank() ? id : displayName;
        lore = lore == null ? List.of() : Collections.unmodifiableList(List.copyOf(lore));
        Map<String, Integer> enchantCopy = new LinkedHashMap<>();
        if (enchantments != null) {
            for (Map.Entry<String, Integer> entry : enchantments.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
                    enchantCopy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        enchantments = Collections.unmodifiableMap(enchantCopy);
    }
}
