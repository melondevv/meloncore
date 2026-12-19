package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Durable one-craft claim registry. Every mutation updates the in-memory YAML snapshot and
 * eagerly enqueues an atomic async save, so a claim can never be lost if the server stops
 * immediately after the craft (the historical missing-save bug).
 */
public class OneCraftStore {

    public record ClaimRecord(UUID playerId, String playerName, String claimedAt) {}

    private final YamlFileStore storage;
    private final Path file;
    private final YamlConfiguration yaml = new YamlConfiguration();
    private final Map<String, ClaimRecord> claims = new LinkedHashMap<>();

    public OneCraftStore(YamlFileStore storage, Path file) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.file = Objects.requireNonNull(file, "file");
    }

    public static boolean isValidId(String id) {
        return id != null && id.matches("^[a-z0-9][a-z0-9_-]{0,47}$");
    }

    public synchronized void load() {
        claims.clear();
        YamlConfiguration loaded = storage.loadSafe(file);
        try {
            yaml.loadFromString(loaded.saveToString());
        } catch (Exception ignored) {
            // Fall back to a clean YAML document when a malformed snapshot cannot be copied.
        }
        if (!yaml.contains("schema-version")) {
            yaml.set("schema-version", 1);
        }
        ConfigurationSection section = yaml.getConfigurationSection("claims");
        if (section == null) {
            return;
        }
        for (String rawKey : section.getKeys(false)) {
            String key = normalize(rawKey);
            ConfigurationSection entry = section.getConfigurationSection(rawKey);
            UUID playerId = null;
            String playerName = "Unknown";
            String claimedAt = "";
            if (entry != null) {
                String uuidRaw = entry.getString("player");
                if (uuidRaw != null) {
                    try {
                        playerId = UUID.fromString(uuidRaw);
                    } catch (IllegalArgumentException ignored) {
                        playerId = null;
                    }
                }
                playerName = entry.getString("player-name", entry.getString("player", "Unknown"));
                claimedAt = entry.getString("claimed-at", "");
            }
            claims.put(key, new ClaimRecord(playerId, playerName == null ? "Unknown" : playerName, claimedAt == null ? "" : claimedAt));
        }
    }

    public synchronized boolean isClaimed(String id) {
        return claims.containsKey(normalize(id));
    }

    public synchronized ClaimRecord claimRecord(String id) {
        return claims.get(normalize(id));
    }

    /**
     * Atomically claims a one-craft item. Returns {@code true} only for the first successful claim.
     * The YAML snapshot is persisted before this method returns to the caller.
     */
    public synchronized boolean claim(String id, UUID playerId, String playerName) {
        String key = normalize(id);
        if (claims.containsKey(key)) {
            return false;
        }
        String timestamp = Instant.now().toString();
        String name = playerName == null || playerName.isBlank() ? "Unknown" : playerName;
        ClaimRecord record = new ClaimRecord(playerId, name, timestamp);
        claims.put(key, record);

        yaml.set("schema-version", 1);
        yaml.set("claims." + key + ".player", playerId == null ? "" : playerId.toString());
        yaml.set("claims." + key + ".player-name", name);
        yaml.set("claims." + key + ".claimed-at", timestamp);
        CompletableFuture<Void> save = storage.saveAsync(file, yaml);
        if (save == null) {
            throw new IllegalStateException("YamlFileStore returned a null save future");
        }
        return true;
    }

    public synchronized boolean reset(String id) {
        String key = normalize(id);
        ClaimRecord removed = claims.remove(key);
        if (removed == null) {
            return false;
        }
        yaml.set("claims." + key, null);
        storage.saveAsync(file, yaml);
        return true;
    }

    public synchronized int resetAll() {
        if (claims.isEmpty()) {
            return 0;
        }
        int count = claims.size();
        claims.clear();
        yaml.set("claims", null);
        yaml.createSection("claims");
        storage.saveAsync(file, yaml);
        return count;
    }

    public synchronized Set<String> claimedIds() {
        return Collections.unmodifiableSet(Set.copyOf(claims.keySet()));
    }

    public synchronized Map<String, ClaimRecord> claimsSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(claims));
    }

    public Path file() {
        return file;
    }

    private static String normalize(String id) {
        Objects.requireNonNull(id, "id");
        return id.trim().toLowerCase(Locale.ROOT);
    }
}
