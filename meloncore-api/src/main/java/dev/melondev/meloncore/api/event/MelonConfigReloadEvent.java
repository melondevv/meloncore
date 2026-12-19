package dev.melondev.meloncore.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

public class MelonConfigReloadEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final boolean success;
    private final List<String> reloadedModules;
    private final List<String> errors;

    public MelonConfigReloadEvent(boolean success, List<String> reloadedModules, List<String> errors) {
        this.success = success;
        this.reloadedModules = List.copyOf(Objects.requireNonNull(reloadedModules, "reloadedModules"));
        this.errors = List.copyOf(Objects.requireNonNull(errors, "errors"));
    }

    public boolean isSuccess() { return success; }
    public List<String> getReloadedModules() { return reloadedModules; }
    public List<String> getErrors() { return errors; }

    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
