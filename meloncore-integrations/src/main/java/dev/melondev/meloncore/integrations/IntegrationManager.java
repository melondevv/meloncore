package dev.melondev.meloncore.integrations;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.integrations.discordsrv.DiscordSrvBridge;
import dev.melondev.meloncore.integrations.luckperms.LuckPermsBridge;
import dev.melondev.meloncore.integrations.miniplaceholders.MiniPlaceholdersBridge;
import dev.melondev.meloncore.integrations.papi.PlaceholderApiBridge;
import dev.melondev.meloncore.integrations.placeholders.PlaceholderResolver;
import dev.melondev.meloncore.integrations.protocollib.ProtocolLibBridge;
import dev.melondev.meloncore.integrations.protocollib.ProtocolLibStatus;
import dev.melondev.meloncore.integrations.worldedit.WorldEditBridge;
import dev.melondev.meloncore.integrations.worldedit.WorldEditSelectionService;
import dev.melondev.meloncore.integrations.worldguard.WorldGuardBridge;
import dev.melondev.meloncore.integrations.worldguard.WorldGuardRegionService;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Coordinates strictly isolated optional third-party plugin integrations.
 * Core functionality always operates cleanly when every optional integration is absent.
 * Each bridge class is only loaded after confirming its target plugin is installed
 * and enabled, and every activation/cleanup path is wrapped against {@link Throwable}
 * so version mismatches or missing classes can never break MelonCore.
 */
public class IntegrationManager {

    private static final String MODULE_CONFIG_ID = "integrations";
    private static final List<String> BRIDGE_KEYS = List.of(
            "luckperms",
            "placeholderapi",
            "miniplaceholders",
            "worldguard",
            "worldedit",
            "discordsrv",
            "protocollib"
    );

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final PermissionService permissions;
    private final AuditLogService auditLog;
    private final ServiceRegistry services;
    private final Logger logger;
    private final Map<String, Boolean> status = new LinkedHashMap<>();

    private LuckPermsBridge luckPermsBridge;
    private PlaceholderApiBridge placeholderApiBridge;
    private MiniPlaceholdersBridge miniPlaceholdersBridge;
    private WorldGuardBridge worldGuardBridge;
    private WorldEditBridge worldEditBridge;
    private DiscordSrvBridge discordSrvBridge;
    private ProtocolLibBridge protocolLibBridge;
    private boolean worldGuardRegistered;
    private boolean worldEditRegistered;
    private boolean protocolLibStatusRegistered;
    private boolean initialized;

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

    public synchronized void initializeAll() {
        if (initialized) {
            shutdownAll();
        }
        status.clear();
        for (String key : BRIDGE_KEYS) {
            recordStatus(key, false);
        }

        YamlConfiguration config = safeModuleConfig();
        if (config == null || !config.getBoolean("enabled", true)) {
            registerProtocolLibStatus(new ProtocolLibStatus(false, "disabled"));
            logger.info("[MelonCore/Integrations] Integrations module disabled in modules/integrations.yml; optional bridges skipped.");
            initialized = true;
            return;
        }

        initializeLuckPerms(config);
        initializePlaceholderApi(config);
        initializeMiniPlaceholders(config);
        initializeWorldGuard(config);
        initializeWorldEdit(config);
        initializeDiscordSrv(config);
        initializeProtocolLib(config);

        initialized = true;
        logger.info("[MelonCore/Integrations] Integration manager initialized ("
                + activeCount() + "/" + BRIDGE_KEYS.size() + " optional bridges active).");
    }

    public synchronized void shutdownAll() {
        if (luckPermsBridge != null) {
            LuckPermsBridge bridge = luckPermsBridge;
            luckPermsBridge = null;
            cleanup("LuckPerms", bridge::disable);
        }
        if (placeholderApiBridge != null) {
            PlaceholderApiBridge bridge = placeholderApiBridge;
            placeholderApiBridge = null;
            cleanup("PlaceholderAPI", bridge::disable);
        }
        if (miniPlaceholdersBridge != null) {
            MiniPlaceholdersBridge bridge = miniPlaceholdersBridge;
            miniPlaceholdersBridge = null;
            cleanup("MiniPlaceholders", bridge::disable);
        }
        if (discordSrvBridge != null) {
            DiscordSrvBridge bridge = discordSrvBridge;
            discordSrvBridge = null;
            cleanup("DiscordSRV", bridge::disable);
        }
        if (protocolLibBridge != null) {
            ProtocolLibBridge bridge = protocolLibBridge;
            protocolLibBridge = null;
            cleanup("ProtocolLib", bridge::disable);
        }
        if (worldEditBridge != null) {
            worldEditBridge = null;
        }
        if (worldEditRegistered) {
            worldEditRegistered = false;
            cleanup("WorldEditSelectionService", () -> services.unregister(WorldEditSelectionService.class));
        }
        if (worldGuardBridge != null) {
            worldGuardBridge = null;
        }
        if (worldGuardRegistered) {
            worldGuardRegistered = false;
            cleanup("WorldGuardRegionService", () -> services.unregister(WorldGuardRegionService.class));
        }
        if (protocolLibStatusRegistered) {
            protocolLibStatusRegistered = false;
            cleanup("ProtocolLibStatus", () -> services.unregister(ProtocolLibStatus.class));
        }
        cleanup("permission metadata providers", permissions::clearExternalMetaProviders);
        cleanup("audit external sink", () -> auditLog.setExternalSink(null));
        status.clear();
        initialized = false;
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

    private void initializeLuckPerms(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "luckperms")) {
            return;
        }
        if (!isPluginActive("LuckPerms")) {
            logger.info("[MelonCore/Integrations] LuckPerms not installed; using native permission resolution.");
            return;
        }
        try {
            LuckPermsBridge bridge = new LuckPermsBridge(permissions, logger);
            if (bridge.enable()) {
                this.luckPermsBridge = bridge;
                recordStatus("luckperms", true);
                logger.info("[MelonCore/Integrations] LuckPerms bridge active (prefix and primary-group metadata registered).");
            } else {
                bridge.disable();
                logger.info("[MelonCore/Integrations] LuckPerms present but bridge inactive; using native permissions.");
            }
        } catch (Throwable t) {
            recordStatus("luckperms", false);
            logBridgeFailure("LuckPerms", t);
        }
    }

    private void initializePlaceholderApi(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "placeholderapi")) {
            return;
        }
        if (!isPluginActive("PlaceholderAPI")) {
            logger.info("[MelonCore/Integrations] PlaceholderAPI not installed; external placeholder hooks skipped.");
            return;
        }
        try {
            PlaceholderResolver resolver = new PlaceholderResolver(services);
            PlaceholderApiBridge bridge = new PlaceholderApiBridge(plugin, resolver, logger);
            if (bridge.enable()) {
                this.placeholderApiBridge = bridge;
                recordStatus("placeholderapi", true);
                logger.info("[MelonCore/Integrations] PlaceholderAPI expansion active (identifier=meloncore).");
            } else {
                bridge.disable();
                logger.info("[MelonCore/Integrations] PlaceholderAPI present but expansion could not register.");
            }
        } catch (Throwable t) {
            recordStatus("placeholderapi", false);
            logBridgeFailure("PlaceholderAPI", t);
        }
    }

    private void initializeMiniPlaceholders(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "miniplaceholders")) {
            return;
        }
        if (!isPluginActive("MiniPlaceholders")) {
            logger.info("[MelonCore/Integrations] MiniPlaceholders not installed; native MiniMessage tags only.");
            return;
        }
        try {
            PlaceholderResolver resolver = new PlaceholderResolver(services);
            MiniPlaceholdersBridge bridge = new MiniPlaceholdersBridge(resolver, logger);
            if (bridge.enable()) {
                this.miniPlaceholdersBridge = bridge;
                recordStatus("miniplaceholders", true);
                logger.info("[MelonCore/Integrations] MiniPlaceholders expansion active (identifier=meloncore).");
            } else {
                bridge.disable();
                logger.info("[MelonCore/Integrations] MiniPlaceholders present but expansion could not register.");
            }
        } catch (Throwable t) {
            recordStatus("miniplaceholders", false);
            logBridgeFailure("MiniPlaceholders", t);
        }
    }

    private void initializeWorldGuard(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "worldguard")) {
            return;
        }
        if (!isPluginActive("WorldGuard")) {
            logger.info("[MelonCore/Integrations] WorldGuard not installed; region checks skipped safely.");
            return;
        }
        try {
            WorldGuardBridge bridge = new WorldGuardBridge(logger);
            services.register(WorldGuardRegionService.class, bridge);
            this.worldGuardBridge = bridge;
            this.worldGuardRegistered = true;
            recordStatus("worldguard", true);
            logger.info("[MelonCore/Integrations] WorldGuard region service registered.");
        } catch (Throwable t) {
            recordStatus("worldguard", false);
            logBridgeFailure("WorldGuard", t);
        }
    }

    private void initializeWorldEdit(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "worldedit")) {
            return;
        }
        if (!isPluginActive("WorldEdit")) {
            logger.info("[MelonCore/Integrations] WorldEdit not installed; selection prefill skipped safely.");
            return;
        }
        try {
            WorldEditBridge bridge = new WorldEditBridge(logger);
            services.register(WorldEditSelectionService.class, bridge);
            this.worldEditBridge = bridge;
            this.worldEditRegistered = true;
            recordStatus("worldedit", true);
            logger.info("[MelonCore/Integrations] WorldEdit selection service registered.");
        } catch (Throwable t) {
            recordStatus("worldedit", false);
            logBridgeFailure("WorldEdit", t);
        }
    }

    private void initializeDiscordSrv(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "discordsrv")) {
            return;
        }
        if (!isPluginActive("DiscordSRV")) {
            logger.info("[MelonCore/Integrations] DiscordSRV not installed; staff audit remains local-only.");
            return;
        }
        String channel = config.getString("integrations.discordsrv.audit-channel", "");
        try {
            DiscordSrvBridge bridge = new DiscordSrvBridge(logger, channel);
            if (bridge.enable()) {
                this.discordSrvBridge = bridge;
                auditLog.setExternalSink(bridge::forward);
                recordStatus("discordsrv", true);
                logger.info("[MelonCore/Integrations] DiscordSRV audit forwarding active for the configured channel.");
            } else {
                bridge.disable();
                logger.info("[MelonCore/Integrations] DiscordSRV present but audit forwarding inactive (verify channel id).");
            }
        } catch (Throwable t) {
            recordStatus("discordsrv", false);
            logBridgeFailure("DiscordSRV", t);
        }
    }

    private void initializeProtocolLib(YamlConfiguration config) {
        if (!isBridgeEnabled(config, "protocollib")) {
            registerProtocolLibStatus(new ProtocolLibStatus(false, "disabled"));
            logger.info("[MelonCore/Integrations] ProtocolLib bridge disabled by configuration.");
            return;
        }
        if (!isPluginActive("ProtocolLib")) {
            registerProtocolLibStatus(new ProtocolLibStatus(false, "not-installed"));
            logger.info("[MelonCore/Integrations] ProtocolLib not installed; optional reflective bridge inactive.");
            return;
        }
        try {
            ProtocolLibBridge bridge = new ProtocolLibBridge(logger);
            ProtocolLibStatus protocolStatus = bridge.enable();
            registerProtocolLibStatus(protocolStatus);
            if (protocolStatus.available()) {
                this.protocolLibBridge = bridge;
                recordStatus("protocollib", true);
            } else {
                bridge.disable();
            }
        } catch (Throwable t) {
            recordStatus("protocollib", false);
            registerProtocolLibStatus(new ProtocolLibStatus(false, "not-installed"));
            logBridgeFailure("ProtocolLib", t);
        }
    }

    private void registerProtocolLibStatus(ProtocolLibStatus protocolStatus) {
        try {
            services.register(ProtocolLibStatus.class, protocolStatus);
            protocolLibStatusRegistered = true;
        } catch (Throwable t) {
            logger.warning("[MelonCore/Integrations] Failed to expose ProtocolLibStatus service ("
                    + t.getClass().getSimpleName() + ").");
        }
    }

    private boolean isBridgeEnabled(YamlConfiguration config, String bridgeKey) {
        return config.getBoolean("integrations." + bridgeKey + ".enabled", true);
    }

    private YamlConfiguration safeModuleConfig() {
        try {
            return configManager.moduleConfig(MODULE_CONFIG_ID);
        } catch (Throwable t) {
            logger.warning("[MelonCore/Integrations] Could not read modules/integrations.yml ("
                    + t.getClass().getSimpleName() + "); optional bridges skipped.");
            return null;
        }
    }

    private boolean isPluginActive(String pluginName) {
        try {
            Server server = plugin.getServer();
            if (server == null) {
                return false;
            }
            PluginManager pluginManager = server.getPluginManager();
            if (pluginManager == null) {
                return false;
            }
            Plugin target = pluginManager.getPlugin(pluginName);
            return target != null && target.isEnabled() && pluginManager.isPluginEnabled(pluginName);
        } catch (Throwable t) {
            return false;
        }
    }

    private int activeCount() {
        int count = 0;
        for (Boolean value : status.values()) {
            if (Boolean.TRUE.equals(value)) {
                count++;
            }
        }
        return count;
    }

    private void logBridgeFailure(String bridgeName, Throwable t) {
        logger.warning("[MelonCore/Integrations] " + bridgeName + " bridge unavailable ("
                + t.getClass().getSimpleName() + "); continuing without it.");
    }

    private void cleanup(String label, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            logger.warning("[MelonCore/Integrations] Cleanup error for " + label + " ("
                    + t.getClass().getSimpleName() + ").");
        }
    }
}
