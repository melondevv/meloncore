package dev.melondev.meloncore.integrations.papi;

import dev.melondev.meloncore.integrations.placeholders.PlaceholderResolver;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;
import java.util.logging.Logger;

/**
 * Optional PlaceholderAPI bridge exposing live MelonCore placeholders under the
 * {@code meloncore} identifier. Loaded only when PlaceholderAPI is installed and
 * enabled; unregisters its expansion cleanly on shutdown.
 */
public final class PlaceholderApiBridge {

    private final JavaPlugin plugin;
    private final PlaceholderResolver resolver;
    private final Logger logger;
    private PlaceholderExpansion expansion;

    public PlaceholderApiBridge(JavaPlugin plugin, PlaceholderResolver resolver, Logger logger) {
        this.plugin = plugin;
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public boolean enable() {
        try {
            MelonExpansion created = new MelonExpansion(resolver, resolveVersion());
            if (!created.register()) {
                logger.warning("[MelonCore/Integrations] PlaceholderAPI rejected the meloncore expansion registration.");
                return false;
            }
            this.expansion = created;
            return true;
        } catch (Throwable t) {
            logger.warning("[MelonCore/Integrations] PlaceholderAPI expansion failed to load ("
                    + t.getClass().getSimpleName() + ").");
            disable();
            return false;
        }
    }

    public void disable() {
        PlaceholderExpansion current = expansion;
        expansion = null;
        if (current != null) {
            try {
                current.unregister();
            } catch (Throwable t) {
                logger.warning("[MelonCore/Integrations] PlaceholderAPI expansion failed to unregister ("
                        + t.getClass().getSimpleName() + ").");
            }
        }
    }

    public boolean isRegistered() {
        PlaceholderExpansion current = expansion;
        if (current == null) {
            return false;
        }
        try {
            return current.isRegistered();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private String resolveVersion() {
        try {
            if (plugin != null && plugin.getPluginMeta() != null) {
                String version = plugin.getPluginMeta().getVersion();
                if (version != null && !version.isBlank()) {
                    return version;
                }
            }
        } catch (Throwable ignored) {
            // Fall back to a safe static version string.
        }
        return "1.0.0";
    }

    private static final class MelonExpansion extends PlaceholderExpansion {

        private final PlaceholderResolver resolver;
        private final String version;

        private MelonExpansion(PlaceholderResolver resolver, String version) {
            this.resolver = resolver;
            this.version = version;
        }

        @Override
        public String getIdentifier() {
            return "meloncore";
        }

        @Override
        public String getAuthor() {
            return "MelonDev";
        }

        @Override
        public String getVersion() {
            return version;
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onRequest(OfflinePlayer player, String params) {
            try {
                return resolver.resolvePapi(player, params);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
