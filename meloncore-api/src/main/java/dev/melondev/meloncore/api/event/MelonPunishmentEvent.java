package dev.melondev.meloncore.api.event;

import dev.melondev.meloncore.api.model.PunishmentRecord;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

public class MelonPunishmentEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final PunishmentRecord record;
    private boolean cancelled;

    public MelonPunishmentEvent(PunishmentRecord record) {
        this.record = Objects.requireNonNull(record, "record");
    }

    public PunishmentRecord getRecord() { return record; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
