package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Privacy-first salted-hash Anti-Alt tracker. Raw IP addresses are never persisted;
 * only an HMAC-SHA256 digest keyed by a persisted random salt is stored in
 * {@code data/anti-alt.yml}. Supports per-UUID and per-IP-hash exemptions.
 */
public final class AntiAltService {

    public record JoinDecision(
            boolean allowed,
            boolean exceeded,
            boolean blocked,
            boolean exempt,
            int linkedCount,
            String ipHash
    ) {}

    private static final String SCHEMA_KEY = "schema-version";

    private final Path dataFile;
    private final YamlFileStore store;
    private final Object lock = new Object();

    private final Map<String, Set<UUID>> linkedByHash = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastHashByPlayer = new ConcurrentHashMap<>();
    private final Set<UUID> exemptUuids = ConcurrentHashMap.newKeySet();
    private final Set<String> exemptHashes = ConcurrentHashMap.newKeySet();
    private volatile String salt = "";

    public AntiAltService(Path dataFile, YamlFileStore store) {
        this.dataFile = Objects.requireNonNull(dataFile, "dataFile").toAbsolutePath().normalize();
        this.store = Objects.requireNonNull(store, "store");
    }

    public void load() {
        synchronized (lock) {
            linkedByHash.clear();
            lastHashByPlayer.clear();
            exemptUuids.clear();
            exemptHashes.clear();
            YamlConfiguration yaml = store.loadSafe(dataFile);
            String storedSalt = yaml.getString("salt", "");
            boolean dirty = false;
            if (!isValidSalt(storedSalt)) {
                storedSalt = generateSalt();
                dirty = true;
            }
            this.salt = storedSalt;

            for (String uuidString : yaml.getStringList("exempt-uuids")) {
                parseUuid(uuidString).ifPresent(exemptUuids::add);
            }
            for (String hash : yaml.getStringList("exempt-ip-hashes")) {
                if (hash != null && !hash.isBlank()) {
                    exemptHashes.add(hash.trim().toLowerCase(Locale.ROOT));
                }
            }
            ConfigurationSection linkedSection = yaml.getConfigurationSection("linked");
            if (linkedSection != null) {
                for (String hash : linkedSection.getKeys(false)) {
                    if (hash == null || hash.isBlank()) {
                        continue;
                    }
                    Set<UUID> set = ConcurrentHashMap.newKeySet();
                    for (String uuidString : yaml.getStringList("linked." + hash)) {
                        parseUuid(uuidString).ifPresent(set::add);
                    }
                    if (!set.isEmpty()) {
                        linkedByHash.put(hash, set);
                    }
                }
            }
            ConfigurationSection playerSection = yaml.getConfigurationSection("player-hashes");
            if (playerSection != null) {
                for (String uuidKey : playerSection.getKeys(false)) {
                    parseUuid(uuidKey).ifPresent(uuid -> {
                        String hash = playerSection.getString(uuidKey);
                        if (hash != null && !hash.isBlank()) {
                            lastHashByPlayer.put(uuid, hash.trim().toLowerCase(Locale.ROOT));
                        }
                    });
                }
            }
            if (dirty) {
                saveAsync();
                store.awaitPath(dataFile, 3, TimeUnit.SECONDS);
            }
        }
    }

    public String salt() {
        return salt;
    }

    /**
     * Deterministic salted HMAC-SHA256 hash of a raw IP string. Never returns or persists
     * the raw IP; the result is a 64-character lowercase hex digest.
     */
    public String hashIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return "";
        }
        String currentSalt = this.salt;
        if (currentSalt == null || currentSalt.isBlank()) {
            throw new IllegalStateException("AntiAltService has not been loaded");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(currentSalt.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(rawIp.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 is unavailable in this JVM", ex);
        }
    }

    public JoinDecision evaluateJoin(UUID playerId, String rawIp, int maxAccountsPerIp, boolean alertOnly) {
        if (playerId == null || rawIp == null || rawIp.isBlank() || salt.isEmpty()) {
            return new JoinDecision(true, false, false, false, 0, "");
        }
        String hash = hashIp(rawIp);
        int cap = Math.max(1, maxAccountsPerIp);

        if (exemptUuids.contains(playerId) || exemptHashes.contains(hash)) {
            Set<UUID> existing = linkedByHash.get(hash);
            int count = existing == null ? 0 : existing.size();
            return new JoinDecision(true, false, false, true, count, hash);
        }

        Set<UUID> accounts = linkedByHash.computeIfAbsent(hash, key -> ConcurrentHashMap.newKeySet());
        boolean exceeded;
        boolean added;
        int linkedCount;
        synchronized (accounts) {
            boolean newAccount = !accounts.contains(playerId);
            int eligibleCount = 0;
            for (UUID existing : accounts) {
                if (!exemptUuids.contains(existing)) {
                    eligibleCount++;
                }
            }
            exceeded = newAccount && eligibleCount >= cap;
            if (!exceeded || alertOnly) {
                added = accounts.add(playerId);
            } else {
                added = false;
            }
            linkedCount = accounts.size();
        }

        boolean attributed = !Objects.equals(lastHashByPlayer.put(playerId, hash), hash);
        if (added || attributed) {
            saveAsync();
        }

        if (!exceeded) {
            return new JoinDecision(true, false, false, false, linkedCount, hash);
        }
        if (alertOnly) {
            return new JoinDecision(true, true, false, false, linkedCount, hash);
        }
        return new JoinDecision(false, true, true, false, linkedCount, hash);
    }

    public int linkedCount(String ipHash) {
        if (ipHash == null || ipHash.isBlank()) {
            return 0;
        }
        Set<UUID> set = linkedByHash.get(ipHash);
        if (set == null) {
            return 0;
        }
        synchronized (set) {
            return set.size();
        }
    }

    public Set<UUID> linkedAccounts(String ipHash) {
        if (ipHash == null || ipHash.isBlank()) {
            return Set.of();
        }
        Set<UUID> set = linkedByHash.get(ipHash);
        if (set == null) {
            return Set.of();
        }
        synchronized (set) {
            return Set.copyOf(set);
        }
    }

    public String hashFor(UUID playerId) {
        return playerId == null ? null : lastHashByPlayer.get(playerId);
    }

    public boolean isUuidExempt(UUID playerId) {
        return playerId != null && exemptUuids.contains(playerId);
    }

    public boolean isHashExempt(String ipHash) {
        return ipHash != null && exemptHashes.contains(ipHash.trim().toLowerCase(Locale.ROOT));
    }

    public boolean addExemptUuid(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        boolean changed = exemptUuids.add(playerId);
        if (changed) {
            saveAsync();
        }
        return changed;
    }

    public boolean removeExemptUuid(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        boolean changed = exemptUuids.remove(playerId);
        if (changed) {
            saveAsync();
        }
        return changed;
    }

    public boolean toggleExemptUuid(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        if (exemptUuids.remove(playerId)) {
            saveAsync();
            return false;
        }
        exemptUuids.add(playerId);
        saveAsync();
        return true;
    }

    public boolean addExemptHash(String rawHash) {
        if (rawHash == null || rawHash.isBlank()) {
            return false;
        }
        boolean changed = exemptHashes.add(rawHash.trim().toLowerCase(Locale.ROOT));
        if (changed) {
            saveAsync();
        }
        return changed;
    }

    public boolean removeExemptHash(String rawHash) {
        if (rawHash == null || rawHash.isBlank()) {
            return false;
        }
        boolean changed = exemptHashes.remove(rawHash.trim().toLowerCase(Locale.ROOT));
        if (changed) {
            saveAsync();
        }
        return changed;
    }

    public Set<UUID> exemptUuids() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(exemptUuids));
    }

    public Set<String> exemptHashes() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(exemptHashes));
    }

    /**
     * Serializes and schedules an atomic async YAML save on the calling thread.
     */
    public void saveAsync() {
        if (store == null || dataFile == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set(SCHEMA_KEY, 1);
        yaml.set("salt", salt);

        Map<String, Set<UUID>> linkedSnapshot = new TreeMap<>();
        for (Map.Entry<String, Set<UUID>> entry : linkedByHash.entrySet()) {
            Set<UUID> set = entry.getValue();
            synchronized (set) {
                linkedSnapshot.put(entry.getKey(), Set.copyOf(set));
            }
        }
        for (Map.Entry<String, Set<UUID>> entry : linkedSnapshot.entrySet()) {
            List<String> ids = new ArrayList<>();
            for (UUID id : entry.getValue()) {
                ids.add(id.toString());
            }
            Collections.sort(ids);
            yaml.set("linked." + entry.getKey(), ids);
        }

        List<String> exemptIds = new ArrayList<>();
        for (UUID id : exemptUuids) {
            exemptIds.add(id.toString());
        }
        Collections.sort(exemptIds);
        yaml.set("exempt-uuids", exemptIds);

        List<String> exemptHashList = new ArrayList<>(exemptHashes);
        Collections.sort(exemptHashList);
        yaml.set("exempt-ip-hashes", exemptHashList);

        Map<UUID, String> hashSnapshot = new TreeMap<>(lastHashByPlayer);
        for (Map.Entry<UUID, String> entry : hashSnapshot.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                yaml.set("player-hashes." + entry.getKey(), entry.getValue());
            }
        }

        store.saveAsync(dataFile, yaml);
    }

    private static boolean isValidSalt(String raw) {
        return raw != null && raw.matches("[0-9a-f]{16,128}");
    }

    private static String generateSalt() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static java.util.Optional<UUID> parseUuid(String raw) {
        if (raw == null) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.of(UUID.fromString(raw.trim()));
        } catch (IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    Map<String, Integer> snapshotCountsForTesting() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Set<UUID>> entry : linkedByHash.entrySet()) {
            out.put(entry.getKey(), linkedCount(entry.getKey()));
        }
        return out;
    }
}
