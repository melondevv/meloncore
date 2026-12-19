package dev.melondev.meloncore.integrations;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Coordinates strictly isolated optional third-party plugin integrations.
 * Core functionality always operates cleanly when every optional integration is absent.
 */
public class IntegrationManager {

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final PermissionService permissions;
    private final AuditLogService auditLog;
    private final ServiceRegistry services;
    private final Logger logger;
    private final Map<String, Boolean> status = new LinkedHashMap<>();

    public IntegrationManager(
            JavaPlugin plugin,
            ConfigManager configManager,
            PermissionService permissions,
            AuditLogService auditLog,
            ServiceRegistry services,
            Logger logger
    ) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.services = Objects.requireNonNull(services, "services");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public void initializeAll() {
        // Optional bridges are registered in Phase 5 (Team 6) with strict classloader isolation
        logger.info("[MelonCore/Integrations] Integration manager initialized.");
    }

    public void shutdownAll() {
        permissions.clearExternalMetaProviders();
        auditLog.setExternalSink(null);
        status.clear();
    }

    public Map<String, Boolean> activeIntegrations() {
        return Collections.unmodifiableMap(status);
    }

    protected void recordStatus(String name, boolean active) {
        status.put(name, active);
    }

    protected JavaPlugin plugin() { return plugin; }
    protected ConfigManager configManager() { return configManager; }
    protected PermissionService permissions() { return permissions; }
    protected AuditLogService auditLog() { return auditLog; }
    protected ServiceRegistry services() { return services; }
    protected Logger logger() { return logger; }
}
