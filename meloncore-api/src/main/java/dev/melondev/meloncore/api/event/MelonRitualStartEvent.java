package dev.melondev.meloncore.api.event;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

public class MelonRitualStartEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String altarId;
    private final Location location;
    private boolean cancelled;

    public MelonRitualStartEvent(Player player, String altarId, Location location) {
        this.player = Objects.requireNonNull(player, "player");
        this.altarId = Objects.requireNonNull(altarId, "altarId");
        this.location = Objects.requireNonNull(location, "location").clone();
    }

    public Player getPlayer() { return player; }
    public String getAltarId() { return altarId; }
    public Location getLocation() { return location.clone(); }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
