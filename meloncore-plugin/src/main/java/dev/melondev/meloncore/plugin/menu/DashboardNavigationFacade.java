package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.ModuleManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.wizard.SetupWizardService;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Navigation facade for MelonCore's central Player, Staff, and Admin dashboards.
 * Phase 6 wires this into {@code /melon}, {@code /melon staff}, and {@code /melon admin};
 * every menu uses only core services and public {@code meloncore-api} services.
 */
public final class DashboardNavigationFacade {

    private final GuiEngine guiEngine;
    private final MessageService messages;
    private final PermissionService permissions;
    private final ConfigManager configManager;
    private final ModuleManager moduleManager;
    private final AuditLogService auditLog;
    private final SetupWizardService setupWizard;
    private final ServiceRegistry services;
    private final Supplier<Map<String, Boolean>> integrationStatusSupplier;
    private final Set<UUID> mutedDefensiveAlerts = ConcurrentHashMap.newKeySet();
    private volatile GuiSettings settings;

    public DashboardNavigationFacade(
            GuiEngine guiEngine,
            MessageService messages,
            PermissionService permissions,
            ConfigManager configManager,
            ModuleManager moduleManager,
            AuditLogService auditLog,
            SetupWizardService setupWizard,
            ServiceRegistry services,
            Supplier<Map<String, Boolean>> integrationStatusSupplier
    ) {
        this.guiEngine = Objects.requireNonNull(guiEngine, "guiEngine");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.moduleManager = Objects.requireNonNull(moduleManager, "moduleManager");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.setupWizard = Objects.requireNonNull(setupWizard, "setupWizard");
        this.services = Objects.requireNonNull(services, "services");
        this.integrationStatusSupplier = integrationStatusSupplier == null ? () -> Map.of() : integrationStatusSupplier;
        reloadGuiConfig();
    }

    public void openPlayerDashboard(Player player) {
        Objects.requireNonNull(player, "player");
        guiEngine.open(player, new PlayerDashboardMenu(this));
    }

    public void openStaffDashboard(Player player) {
        Objects.requireNonNull(player, "player");
        guiEngine.open(player, new StaffDashboardMenu(this));
    }

    public void openAdminDashboard(Player player) {
        Objects.requireNonNull(player, "player");
        guiEngine.open(player, new AdminDashboardMenu(this));
    }

    public void reloadGuiConfig() {
        this.settings = GuiSettings.load(configManager.moduleConfigPath("gui"));
    }

    void openPlayerSearch(Player player, String query) {
        PlayerDashboardMenu.PlayerSearchResultsMenu menu = new PlayerDashboardMenu.PlayerSearchResultsMenu(this);
        menu.setSearchQuery(query);
        guiEngine.open(player, menu);
    }

    GuiSettings settings() {
        return settings;
    }

    GuiEngine guiEngine() {
        return guiEngine;
    }

    MessageService messages() {
        return messages;
    }

    PermissionService permissions() {
        return permissions;
    }

    public void clearPlayerState(UUID playerId) {
        if (playerId != null) {
            mutedDefensiveAlerts.remove(playerId);
        }
    }

    boolean defensiveAlertsEnabled(UUID playerId) {
        return playerId != null && !mutedDefensiveAlerts.contains(playerId);
    }

    boolean toggleDefensiveAlerts(UUID playerId) {
        if (playerId == null) {
            return true;
        }
        if (mutedDefensiveAlerts.contains(playerId)) {
            mutedDefensiveAlerts.remove(playerId);
            return true;
        }
        mutedDefensiveAlerts.add(playerId);
        return false;
    }

    ConfigManager configManager() {
        return configManager;
    }

    ModuleManager moduleManager() {
        return moduleManager;
    }

    AuditLogService auditLog() {
        return auditLog;
    }

    SetupWizardService setupWizard() {
        return setupWizard;
    }

    ServiceRegistry services() {
        return services;
    }

    Map<String, Boolean> integrationStatuses() {
        try {
            Map<String, Boolean> statuses = integrationStatusSupplier.get();
            return statuses == null ? Map.of() : statuses;
        } catch (Throwable ignored) {
            return Map.of();
        }
    }
}
