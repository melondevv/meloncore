package dev.melondev.meloncore.api.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PunishmentRecord(
        String id,
        Type type,
        UUID targetId,
        String targetName,
        UUID actorId,
        String actorName,
        String reason,
        Instant issuedAt,
        Instant expiresAt,
        boolean active,
        Instant revokedAt,
        String revokedBy
) {
    public enum Type {
        BAN,
        TEMPBAN,
        MUTE,
        TEMPMUTE,
        WARN,
        KICK
    }

    public PunishmentRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(targetName, "targetName");
        Objects.requireNonNull(actorName, "actorName");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(issuedAt, "issuedAt");
    }

    public boolean isCurrentlyActive(Instant now) {
        if (!active) {
            return false;
        }
        return expiresAt == null || expiresAt.isAfter(now);
    }
}
