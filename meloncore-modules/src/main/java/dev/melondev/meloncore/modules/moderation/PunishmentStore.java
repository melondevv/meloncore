package dev.melondev.meloncore.modules.moderation;

import dev.melondev.meloncore.api.model.PunishmentRecord;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * UUID-keyed persistent punishment ledger backed by {@code data/punishments.yml}.
 * Tracks full history and expiry-aware active bans/mutes in memory with atomic async saves.
 */
public final class PunishmentStore {

    private static final Set<PunishmentRecord.Type> BAN_TYPES =
            Set.of(PunishmentRecord.Type.BAN, PunishmentRecord.Type.TEMPBAN);
    private static final Set<PunishmentRecord.Type> MUTE_TYPES =
            Set.of(PunishmentRecord.Type.MUTE, PunishmentRecord.Type.TEMPMUTE);

    private final Map<UUID, List<PunishmentRecord>> records = new LinkedHashMap<>();

    public synchronized void clear() {
        records.clear();
    }

    public synchronized void load(YamlConfiguration yaml) {
        records.clear();
        if (yaml == null) {
            return;
        }
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String uuidKey : players.getKeys(false)) {
            UUID targetId;
            try {
                targetId = UUID.fromString(uuidKey);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            ConfigurationSection history = players.getConfigurationSection(uuidKey);
            if (history == null) {
                continue;
            }
            List<PunishmentRecord> list = new ArrayList<>();
            for (String recordKey : history.getKeys(false)) {
                ConfigurationSection section = history.getConfigurationSection(recordKey);
                if (section == null) {
                    continue;
                }
                PunishmentRecord record = readRecord(section, targetId);
                if (record != null) {
                    list.add(record);
                }
            }
            if (!list.isEmpty()) {
                records.put(targetId, list);
            }
        }
    }

    public synchronized void writeTo(YamlConfiguration yaml) {
        if (yaml == null) {
            return;
        }
        yaml.set("players", null);
        for (Map.Entry<UUID, List<PunishmentRecord>> entry : records.entrySet()) {
            String base = "players." + entry.getKey() + ".";
            for (PunishmentRecord record : entry.getValue()) {
                String path = base + record.id() + ".";
                yaml.set(path + "id", record.id());
                yaml.set(path + "type", record.type().name());
                yaml.set(path + "target-id", record.targetId().toString());
                yaml.set(path + "target-name", record.targetName());
                yaml.set(path + "actor-id", record.actorId() == null ? null : record.actorId().toString());
                yaml.set(path + "actor-name", record.actorName());
                yaml.set(path + "reason", record.reason());
                yaml.set(path + "issued-at", record.issuedAt().toEpochMilli());
                yaml.set(path + "expires-at", record.expiresAt() == null ? null : record.expiresAt().toEpochMilli());
                yaml.set(path + "active", record.active());
                yaml.set(path + "revoked-at", record.revokedAt() == null ? null : record.revokedAt().toEpochMilli());
                yaml.set(path + "revoked-by", record.revokedBy());
            }
        }
    }

    public synchronized void add(PunishmentRecord record) {
        List<PunishmentRecord> list = records.computeIfAbsent(record.targetId(), id -> new ArrayList<>());
        list.removeIf(existing -> existing.id().equals(record.id()));
        list.add(record);
    }

    public synchronized Optional<PunishmentRecord> activeBan(UUID playerId, Instant now) {
        return latestActive(playerId, now, BAN_TYPES);
    }

    public synchronized Optional<PunishmentRecord> activeMute(UUID playerId, Instant now) {
        return latestActive(playerId, now, MUTE_TYPES);
    }

    private Optional<PunishmentRecord> latestActive(
            UUID playerId,
            Instant now,
            Set<PunishmentRecord.Type> types
    ) {
        List<PunishmentRecord> list = records.get(playerId);
        if (list == null || list.isEmpty()) {
            return Optional.empty();
        }
        PunishmentRecord latest = null;
        for (PunishmentRecord record : list) {
            if (!types.contains(record.type())) {
                continue;
            }
            if (!record.isCurrentlyActive(now)) {
                continue;
            }
            if (latest == null || record.issuedAt().isAfter(latest.issuedAt())) {
                latest = record;
            }
        }
        return Optional.ofNullable(latest);
    }

    public synchronized List<PunishmentRecord> history(UUID playerId) {
        List<PunishmentRecord> list = records.get(playerId);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        List<PunishmentRecord> copy = new ArrayList<>(list);
        copy.sort(Comparator.comparing(PunishmentRecord::issuedAt).reversed());
        return List.copyOf(copy);
    }

    public synchronized int revoke(
            UUID playerId,
            Set<PunishmentRecord.Type> types,
            String revokedBy,
            Instant now
    ) {
        List<PunishmentRecord> list = records.get(playerId);
        if (list == null || list.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < list.size(); i++) {
            PunishmentRecord current = list.get(i);
            if (!current.active() || !types.contains(current.type())) {
                continue;
            }
            list.set(i, new PunishmentRecord(
                    current.id(),
                    current.type(),
                    current.targetId(),
                    current.targetName(),
                    current.actorId(),
                    current.actorName(),
                    current.reason(),
                    current.issuedAt(),
                    current.expiresAt(),
                    false,
                    now,
                    revokedBy
            ));
            count++;
        }
        return count;
    }

    public synchronized boolean expireInactive(Instant now) {
        boolean changed = false;
        for (Map.Entry<UUID, List<PunishmentRecord>> entry : records.entrySet()) {
            List<PunishmentRecord> list = entry.getValue();
            for (int i = 0; i < list.size(); i++) {
                PunishmentRecord current = list.get(i);
                if (!current.active() || current.expiresAt() == null) {
                    continue;
                }
                if (!current.expiresAt().isAfter(now)) {
                    list.set(i, new PunishmentRecord(
                            current.id(),
                            current.type(),
                            current.targetId(),
                            current.targetName(),
                            current.actorId(),
                            current.actorName(),
                            current.reason(),
                            current.issuedAt(),
                            current.expiresAt(),
                            false,
                            null,
                            null
                    ));
                    changed = true;
                }
            }
        }
        return changed;
    }

    public synchronized Optional<UUID> findTargetUuidByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        UUID bestId = null;
        Instant bestIssued = null;
        for (Map.Entry<UUID, List<PunishmentRecord>> entry : records.entrySet()) {
            for (PunishmentRecord record : entry.getValue()) {
                if (!record.targetName().equalsIgnoreCase(name)) {
                    continue;
                }
                if (bestIssued == null || record.issuedAt().isAfter(bestIssued)) {
                    bestIssued = record.issuedAt();
                    bestId = entry.getKey();
                }
            }
        }
        return Optional.ofNullable(bestId);
    }

    public synchronized int totalRecords() {
        int count = 0;
        for (List<PunishmentRecord> list : records.values()) {
            count += list.size();
        }
        return count;
    }

    public synchronized boolean isEmpty() {
        return records.isEmpty();
    }

    private PunishmentRecord readRecord(ConfigurationSection section, UUID expectedTarget) {
        try {
            String id = section.getString("id");
            String typeName = section.getString("type");
            if (id == null || typeName == null) {
                return null;
            }
            PunishmentRecord.Type type = PunishmentRecord.Type.valueOf(typeName);
            String targetName = section.getString("target-name", "unknown");
            UUID actorId = parseUuid(section.getString("actor-id"));
            String actorName = section.getString("actor-name", "unknown");
            String reason = section.getString("reason", "-");
            long issuedMillis = section.getLong("issued-at", 0L);
            if (issuedMillis <= 0L) {
                return null;
            }
            Instant issuedAt = Instant.ofEpochMilli(issuedMillis);
            Instant expiresAt = readInstant(section, "expires-at");
            boolean active = section.getBoolean("active", true);
            Instant revokedAt = readInstant(section, "revoked-at");
            String revokedBy = section.getString("revoked-by");
            return new PunishmentRecord(
                    id,
                    type,
                    expectedTarget,
                    targetName,
                    actorId,
                    actorName,
                    reason,
                    issuedAt,
                    expiresAt,
                    active,
                    revokedAt,
                    revokedBy
            );
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Instant readInstant(ConfigurationSection section, String key) {
        if (!section.contains(key)) {
            return null;
        }
        long value = section.getLong(key, 0L);
        return value <= 0L ? null : Instant.ofEpochMilli(value);
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
