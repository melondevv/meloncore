package dev.melondev.meloncore.api.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AuditEntry(
        Instant timestamp,
        UUID actorId,
        String actorName,
        String module,
        String action,
        String target,
        String details
) {
    public AuditEntry {
        Objects.requireNonNull(timestamp, "timestamp");
        Objects.requireNonNull(actorName, "actorName");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(action, "action");
    }
}
