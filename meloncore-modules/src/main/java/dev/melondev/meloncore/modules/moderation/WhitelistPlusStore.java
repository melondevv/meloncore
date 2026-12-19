package dev.melondev.meloncore.modules.moderation;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * UUID-keyed Whitelist+ store persisted to {@code data/whitelist-plus.yml}.
 * Names are retained for readable listings and offline lookup/removal without ever
 * trusting a name as the primary identity for login authorization.
 */
public final class WhitelistPlusStore {

    public record Entry(UUID uuid, String name) {}

    private final Map<UUID, String> entries = new LinkedHashMap<>();

    public synchronized void clear() {
        entries.clear();
    }

    public synchronized void load(YamlConfiguration yaml) {
        entries.clear();
        if (yaml == null) {
            return;
        }
        ConfigurationSection section = yaml.getConfigurationSection("entries");
        if (section == null) {
            return;
        }
        for (String uuidKey : section.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(uuidKey);
                ConfigurationSection entry = section.getConfigurationSection(uuidKey);
                String name = entry == null ? "" : entry.getString("name", "");
                entries.put(uuid, name == null ? "" : name);
            } catch (IllegalArgumentException ignored) {
                // Skip malformed identifiers rather than corrupting the list
            }
        }
    }

    public synchronized void writeTo(YamlConfiguration yaml) {
        if (yaml == null) {
            return;
        }
        yaml.set("entries", null);
        for (Map.Entry<UUID, String> entry : entries.entrySet()) {
            yaml.set("entries." + entry.getKey() + ".name", entry.getValue());
        }
    }

    public synchronized boolean add(UUID uuid, String name) {
        String safeName = name == null ? "" : name;
        boolean isNew = !entries.containsKey(uuid);
        entries.put(uuid, safeName);
        return isNew;
    }

    public synchronized Optional<Entry> remove(UUID uuid) {
        String removed = entries.remove(uuid);
        return removed == null ? Optional.empty() : Optional.of(new Entry(uuid, removed));
    }

    public synchronized Optional<Entry> removeByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        UUID match = null;
        for (Map.Entry<UUID, String> entry : entries.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(name)) {
                match = entry.getKey();
                break;
            }
        }
        if (match == null) {
            return Optional.empty();
        }
        String removed = entries.remove(match);
        return Optional.of(new Entry(match, removed == null ? name : removed));
    }

    public synchronized boolean contains(UUID uuid) {
        return entries.containsKey(uuid);
    }

    public synchronized Optional<String> nameOf(UUID uuid) {
        return Optional.ofNullable(entries.get(uuid));
    }

    public synchronized List<Entry> snapshot() {
        List<Entry> list = new ArrayList<>(entries.size());
        for (Map.Entry<UUID, String> entry : entries.entrySet()) {
            list.add(new Entry(entry.getKey(), entry.getValue()));
        }
        list.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(list);
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized boolean isEmpty() {
        return entries.isEmpty();
    }
}
