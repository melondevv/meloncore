package dev.melondev.meloncore.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

public class MelonCombatTagEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final UUID opponentId;
    private Duration duration;
    private final String reason;
    private boolean cancelled;

    public MelonCombatTagEvent(Player player, UUID opponentId, Duration duration, String reason) {
        this.player = Objects.requireNonNull(player, "player");
        this.opponentId = opponentId;
        this.duration = Objects.requireNonNull(duration, "duration");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    public Player getPlayer() { return player; }
    public UUID getOpponentId() { return opponentId; }
    public Duration getDuration() { return duration; }
    public void setDuration(Duration duration) { this.duration = Objects.requireNonNull(duration, "duration"); }
    public String getReason() { return reason; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
