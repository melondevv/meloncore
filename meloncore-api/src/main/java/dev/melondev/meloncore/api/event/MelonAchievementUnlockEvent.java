package dev.melondev.meloncore.api.event;

import dev.melondev.meloncore.api.model.AchievementRecord;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.UUID;

public class MelonAchievementUnlockEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final AchievementRecord achievement;

    public MelonAchievementUnlockEvent(UUID playerId, AchievementRecord achievement) {
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.achievement = Objects.requireNonNull(achievement, "achievement");
    }

    public UUID getPlayerId() { return playerId; }
    public AchievementRecord getAchievement() { return achievement; }

    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
