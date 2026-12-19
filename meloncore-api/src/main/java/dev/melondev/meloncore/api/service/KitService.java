package dev.melondev.meloncore.api.service;

import dev.melondev.meloncore.api.model.KitSummary;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface KitService {

    Collection<KitSummary> kits();

    Optional<KitSummary> kit(String id);

    Duration remainingCooldown(UUID playerId, String kitId);

    boolean claimKit(Player player, String kitId);

    void resetCooldown(UUID playerId, String kitId);
}
