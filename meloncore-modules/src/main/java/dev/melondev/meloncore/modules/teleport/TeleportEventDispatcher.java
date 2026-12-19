package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.event.MelonTeleportEvent;
import org.bukkit.Bukkit;

/**
 * Strategy used to dispatch the cancellable {@link MelonTeleportEvent} before every teleport.
 * The default implementation calls Bukkit's event bus; unit tests can inject a stub.
 */
@FunctionalInterface
public interface TeleportEventDispatcher {

    /**
     * @return {@code true} if the teleport may proceed, {@code false} if cancelled
     */
    boolean dispatch(MelonTeleportEvent event);

    static TeleportEventDispatcher bukkit() {
        return event -> {
            if (Bukkit.getServer() == null) {
                return true;
            }
            Bukkit.getPluginManager().callEvent(event);
            return !event.isCancelled();
        };
    }
}
