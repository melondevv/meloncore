package dev.melondev.meloncore.core.wizard;

import org.bstats.bukkit.Metrics;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Logger;

/**
 * Strictly opt-in anonymous bStats wrapper. Disabled by default; never instantiates
 * bStats or opens any outbound connection unless explicitly enabled in {@code config.yml}.
 */
public class MetricsService {

    private final JavaPlugin plugin;
    private final int bstatsPluginId;
    private final Logger logger;
    private Metrics metrics;

    public MetricsService(JavaPlugin plugin, int bstatsPluginId, Logger logger) {
        this.plugin = plugin;
        this.bstatsPluginId = bstatsPluginId;
        this.logger = logger;
    }

    public void initializeIfEnabled(boolean enabled) {
        if (!enabled || bstatsPluginId <= 0 || plugin == null) {
            return;
        }
        try {
            this.metrics = new Metrics(plugin, bstatsPluginId);
            logger.info("[MelonCore/Metrics] Optional anonymous metrics enabled.");
        } catch (Throwable ex) {
            logger.warning("[MelonCore/Metrics] Could not start optional metrics: " + ex.getMessage());
        }
    }

    public void shutdown() {
        if (metrics != null) {
            try {
                metrics.shutdown();
            } catch (Throwable ignored) {
                // Best effort
            }
            metrics = null;
        }
    }

    public boolean isRunning() {
        return metrics != null;
    }
}
