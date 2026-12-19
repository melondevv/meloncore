package dev.melondev.meloncore.api.service;

import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.api.model.PunishmentRecord;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ModerationService {

    boolean isVanished(UUID playerId);

    boolean isMuted(UUID playerId);

    boolean isFrozen(UUID playerId);

    Optional<PunishmentRecord> activeMute(UUID playerId);

    Optional<PunishmentRecord> activeBan(UUID playerId);

    List<PunishmentRecord> history(UUID playerId);

    boolean isMaintenanceEnabled();

    List<AuditEntry> recentAuditEntries(int limit);
}
