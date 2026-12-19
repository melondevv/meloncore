package dev.melondev.meloncore.api.event;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

public class MelonTeleportEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Location from;
    private Location destination;
    private final String cause;
    private boolean cancelled;

    public MelonTeleportEvent(Player player, Location from, Location destination, String cause) {
        this.player = Objects.requireNonNull(player, "player");
        this.from = Objects.requireNonNull(from, "from").clone();
        this.destination = Objects.requireNonNull(destination, "destination").clone();
        this.cause = Objects.requireNonNull(cause, "cause");
    }

    public Player getPlayer() { return player; }
    public Location getFrom() { return from.clone(); }
    public Location getDestination() { return destination.clone(); }
    public void setDestination(Location destination) { this.destination = Objects.requireNonNull(destination, "destination").clone(); }
    public String getCause() { return cause; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
