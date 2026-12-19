package dev.melondev.meloncore.integrations.miniplaceholders;

import dev.melondev.meloncore.integrations.placeholders.PlaceholderResolver;
import io.github.miniplaceholders.api.Expansion;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Optional MiniPlaceholders bridge registering {@code <meloncore_*>} audience
 * tags backed by live MelonCore services. Loaded only after confirming the
 * MiniPlaceholders plugin is enabled; unregisters cleanly on shutdown.
 */
public final class MiniPlaceholdersBridge {

    private final PlaceholderResolver resolver;
    private final Logger logger;
    private Expansion expansion;

    public MiniPlaceholdersBridge(PlaceholderResolver resolver, Logger logger) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public boolean enable() {
        try {
            Expansion.Builder builder = Expansion.builder("meloncore")
                    .audiencePlaceholder("kills", (audience, queue, ctx) ->
                            valueTag(resolver.kills(audienceId(audience))))
                    .audiencePlaceholder("deaths", (audience, queue, ctx) ->
                            valueTag(resolver.deaths(audienceId(audience))))
                    .audiencePlaceholder("kdr", (audience, queue, ctx) ->
                            valueTag(resolver.kdr(audienceId(audience))))
                    .audiencePlaceholder("in_combat", (audience, queue, ctx) ->
                            valueTag(resolver.inCombat(audienceId(audience))))
                    .audiencePlaceholder("afk", (audience, queue, ctx) ->
                            valueTag(resolver.afk(audienceId(audience))))
                    .audiencePlaceholder("vanished", (audience, queue, ctx) ->
                            valueTag(resolver.vanished(audienceId(audience))));

            Expansion created = builder.build();
            created.register();
            if (!created.registered()) {
                logger.warning("[MelonCore/Integrations] MiniPlaceholders expansion registration did not persist.");
                return false;
            }
            this.expansion = created;
            return true;
        } catch (Throwable t) {
            logger.warning("[MelonCore/Integrations] MiniPlaceholders expansion failed to load ("
                    + t.getClass().getSimpleName() + ").");
            disable();
            return false;
        }
    }

    public void disable() {
        Expansion current = expansion;
        expansion = null;
        if (current != null) {
            try {
                current.unregister();
            } catch (Throwable t) {
                logger.warning("[MelonCore/Integrations] MiniPlaceholders expansion failed to unregister ("
                        + t.getClass().getSimpleName() + ").");
            }
        }
    }

    public boolean isRegistered() {
        Expansion current = expansion;
        if (current == null) {
            return false;
        }
        try {
            return current.registered();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static UUID audienceId(Audience audience) {
        if (audience instanceof Player player) {
            try {
                return player.getUniqueId();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static Tag valueTag(String value) {
        return Tag.selfClosingInserting(Component.text(value == null ? "" : value));
    }
}
