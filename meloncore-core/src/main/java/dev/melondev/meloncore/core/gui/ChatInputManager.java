package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Timed, Folia-safe chat prompt manager with active expiration timers and explicit user feedback.
 * Avoids lazy timeouts that silently swallow later chat messages.
 */
public class ChatInputManager implements Listener {

    private record PromptSession(
            Consumer<String> onInput,
            Runnable onCancel,
            ScheduledHandle timeoutHandle
    ) {}

    private final PlatformScheduler scheduler;
    private final MessageService messages;
    private final Map<UUID, PromptSession> sessions = new ConcurrentHashMap<>();

    public ChatInputManager(PlatformScheduler scheduler, MessageService messages) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    public void prompt(Player player, Component promptMessage, int timeoutSeconds, Consumer<String> onInput, Runnable onCancel) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(promptMessage, "promptMessage");
        Objects.requireNonNull(onInput, "onInput");

        cancelExisting(player.getUniqueId());
        player.sendMessage(promptMessage);

        int safeSeconds = Math.max(5, Math.min(timeoutSeconds, 120));
        ScheduledHandle timer = scheduler.runAsyncDelayed(() -> {
            PromptSession expired = sessions.remove(player.getUniqueId());
            if (expired != null && player.isOnline()) {
                scheduler.runEntity(player, () -> {
                    messages.send(player, "gui.input-timeout");
                    if (expired.onCancel() != null) {
                        expired.onCancel().run();
                    }
                });
            }
        }, safeSeconds, TimeUnit.SECONDS);

        sessions.put(player.getUniqueId(), new PromptSession(onInput, onCancel, timer));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        PromptSession session = sessions.remove(playerId);
        if (session == null) {
            return;
        }
        event.setCancelled(true);
        session.timeoutHandle().cancel();

        String plain = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Player player = event.getPlayer();
        scheduler.runEntity(player, () -> {
            if ("cancel".equalsIgnoreCase(plain)) {
                messages.send(player, "gui.input-cancelled");
                if (session.onCancel() != null) {
                    session.onCancel().run();
                }
                return;
            }
            session.onInput().accept(plain);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancelExisting(event.getPlayer().getUniqueId());
    }

    public void cancelExisting(UUID playerId) {
        PromptSession old = sessions.remove(playerId);
        if (old != null) {
            old.timeoutHandle().cancel();
        }
    }

    public void clearAll() {
        for (PromptSession s : sessions.values()) {
            s.timeoutHandle().cancel();
        }
        sessions.clear();
    }
}
