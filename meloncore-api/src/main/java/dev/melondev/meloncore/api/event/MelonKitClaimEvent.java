package dev.melondev.meloncore.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

public class MelonKitClaimEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String kitId;
    private boolean cancelled;

    public MelonKitClaimEvent(Player player, String kitId) {
        this.player = Objects.requireNonNull(player, "player");
        this.kitId = Objects.requireNonNull(kitId, "kitId");
    }

    public Player getPlayer() { return player; }
    public String getKitId() { return kitId; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
