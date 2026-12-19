package dev.melondev.meloncore.api.service;

import dev.melondev.meloncore.api.model.CombatTagSnapshot;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

public interface CombatService {

    boolean isInCombat(UUID playerId);

    Optional<CombatTagSnapshot> getTag(UUID playerId);

    void tag(UUID playerId, UUID opponentId, Duration duration, String reason);

    void untag(UUID playerId);

    boolean isPvpEnabled();

    void setPvpEnabled(boolean enabled);

    boolean isGraceActive();

    long graceRemainingSeconds();
}
