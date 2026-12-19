package dev.melondev.meloncore.plugin;

import dev.melondev.meloncore.api.MelonCoreAPI;
import dev.melondev.meloncore.api.module.MelonModuleInfo;
import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.command.CooldownTracker;
import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.ChatInputManager;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.module.ModuleManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import dev.melondev.meloncore.core.wizard.MetricsService;
import dev.melondev.meloncore.core.wizard.SetupWizardService;
import dev.melondev.meloncore.core.wizard.UpdateChecker;
import dev.melondev.meloncore.integrations.IntegrationManager;
import dev.melondev.meloncore.integrations.worldguard.WorldGuardRegionService;
import dev.melondev.meloncore.modules.ModuleCatalog;
import dev.melondev.meloncore.modules.combat.RegionBarrierProvider;
import dev.melondev.meloncore.plugin.menu.DashboardNavigationFacade;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Main plugin bootstrap for MelonCore (MelonDev.shop).
 */
public final class MelonCorePlugin extends JavaPlugin implements Listener {

    private PlatformScheduler scheduler;
    private YamlFileStore storage;
    private BackupManager backups;
    private MigrationRegistry migrations;
    private PlayerDataRepository playerData;
    private ConfigManager configManager;
    private MessageService messages;
    private PermissionService permissions;
    private AuditLogService auditLog;
    private CooldownTracker cooldowns;
    private CommandRegistry commands;
    private ChatInputManager chatInput;
    private GuiEngine gui;
    private ServiceRegistry services;
    private ModuleManager moduleManager;
    private IntegrationManager integrations;
    private SetupWizardService setupWizard;
    private DashboardNavigationFacade dashboards;
    private UpdateChecker updateChecker;
    private MetricsService metrics;
    private MelonCoreApiImpl api;

    @Override
    public void onEnable() {
        long startNs = System.nanoTime();
        Path dataRoot = getDataFolder().toPath();

        this.scheduler = new PlatformScheduler(this);
        this.storage = new YamlFileStore(getLogger());
        this.backups = new BackupManager(dataRoot, getLogger(), 10);
        this.migrations = new MigrationRegistry(backups, dataRoot.resolve("logs"), getLogger());
        this.configManager = new ConfigManager(dataRoot, storage, migrations, this::getResource, getLogger());
        this.messages = new MessageService(dataRoot, storage, this::getResource);
        this.permissions = new PermissionService();
        this.auditLog = new AuditLogService(dataRoot.resolve("logs"), getLogger());
        this.cooldowns = new CooldownTracker();
        this.commands = new CommandRegistry(this, permissions, messages, cooldowns);
        this.chatInput = new ChatInputManager(scheduler, messages);
        this.gui = new GuiEngine(scheduler, permissions, messages, chatInput);
        this.services = new ServiceRegistry();

        this.playerData = new PlayerDataRepository(dataRoot.resolve("players"), storage, migrations, 500);
        this.moduleManager = new ModuleManager(configManager, this::createModuleContext, getLogger());

        for (MelonModule module : ModuleCatalog.createDefaultModules()) {
            moduleManager.register(module);
        }

        Set<String> allConfigFiles = new LinkedHashSet<>(moduleManager.moduleIds());
        allConfigFiles.add("gui");
        allConfigFiles.add("integrations");

        try {
            configManager.loadInitial(allConfigFiles);
            messages.load();
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "[MelonCore] Fatal error initializing configuration files", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        backups.setMaxBackups(configManager.globalConfig().getInt("storage.max-backups", 10));
        playerData.setMaxCachedEntries(configManager.globalConfig().getInt("storage.player-cache-limit", 500));

        getServer().getPluginManager().registerEvents(gui, this);
        getServer().getPluginManager().registerEvents(chatInput, this);
        getServer().getPluginManager().registerEvents(this, this);

        this.setupWizard = new SetupWizardService(configManager, moduleManager, messages, gui, auditLog);
        this.integrations = new IntegrationManager(this, configManager, permissions, auditLog, services, getLogger());
        this.dashboards = new DashboardNavigationFacade(
                gui, messages, permissions, configManager, moduleManager, auditLog,
                setupWizard, services, integrations::activeIntegrations
        );

        commands.setRootPlayerHandler(dashboards::openPlayerDashboard);
        registerCoreSubCommands();
        commands.bindRootCommand();

        moduleManager.enableAll();

        integrations.initializeAll();
        wireOptionalWorldGuardBarrier();

        String version = getPluginMeta().getVersion();
        this.api = new MelonCoreApiImpl(version, scheduler, moduleManager, services);
        MelonCoreAPI.Holder.register(api);
        Bukkit.getServicesManager().register(MelonCoreAPI.class, api, this, ServicePriority.Normal);

        this.updateChecker = new UpdateChecker(version, scheduler, getLogger());
        updateChecker.checkAsyncIfEnabled(configManager.globalConfig().getBoolean("updates.check-enabled", false));

        this.metrics = new MetricsService(this, configManager.globalConfig().getInt("metrics.bstats-id", 0), getLogger());
        metrics.initializeIfEnabled(configManager.globalConfig().getBoolean("metrics.enabled", false));

        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
        getLogger().info("[MelonCore] v" + version + " enabled in " + elapsedMs + "ms"
                + " (platform=" + (scheduler.isFolia() ? "Folia" : "Paper/Purpur")
                + ", modules=" + moduleManager.moduleIds().size() + ").");
    }

    private void wireOptionalWorldGuardBarrier() {
        services.find(WorldGuardRegionService.class).ifPresent(wg -> {
            services.register(RegionBarrierProvider.class, (player, from, destination) -> {
                if (destination == null) {
                    return false;
                }
                String blockedRegion = configManager.moduleConfig("combat")
                        .getString("restrictions.worldguard-barrier-region", "");
                if (blockedRegion == null || blockedRegion.isBlank()) {
                    return false;
                }
                return wg.isInRegion(destination, blockedRegion);
            });
        });
    }

    @Override
    public void onDisable() {
        if (api != null) {
            MelonCoreAPI.Holder.unregister(api);
            Bukkit.getServicesManager().unregister(MelonCoreAPI.class, api);
        }
        if (gui != null) {
            gui.closeAllOpenMenus();
        }
        if (integrations != null) {
            integrations.shutdownAll();
        }
        if (moduleManager != null) {
            moduleManager.disableAll();
        }
        if (commands != null) {
            commands.unregisterAllDynamic();
        }
        if (playerData != null) {
            playerData.saveAllCached();
        }
        if (scheduler != null) {
            scheduler.cancelAll();
        }
        if (metrics != null) {
            metrics.shutdown();
        }
        if (storage != null) {
            storage.close();
        }
        if (auditLog != null) {
            auditLog.close();
        }
        if (services != null) {
            services.clear();
        }
        getLogger().info("[MelonCore] Disabled cleanly.");
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (cooldowns != null) {
            cooldowns.clearAllForPlayer(event.getPlayer().getUniqueId());
        }
        if (dashboards != null) {
            dashboards.clearPlayerState(event.getPlayer().getUniqueId());
        }
        if (playerData != null) {
            playerData.saveAndEvict(event.getPlayer().getUniqueId());
        }
    }

    private ModuleContext createModuleContext(String moduleId) {
        return new ModuleContext(
                moduleId, this, getDataFolder().toPath(), scheduler, storage, playerData,
                backups, migrations, configManager, messages, permissions, commands,
                cooldowns, gui, auditLog, services, getLogger()
        );
    }

    private void registerCoreSubCommands() {
        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "menu"; }
            @Override public List<String> aliases() { return List.of("dashboard", "gui"); }
            @Override public String description() { return "Open the MelonCore player dashboard"; }
            @Override public String usage() { return "/melon menu"; }
            @Override public String permission() { return "meloncore.menu.player"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                dashboards.openPlayerDashboard((Player) sender);
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "staff"; }
            @Override public List<String> aliases() { return List.of("mod"); }
            @Override public String description() { return "Open the MelonCore staff moderation dashboard"; }
            @Override public String usage() { return "/melon staff"; }
            @Override public String permission() { return "meloncore.staff.gui"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                dashboards.openStaffDashboard((Player) sender);
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "admin"; }
            @Override public List<String> aliases() { return List.of("settings"); }
            @Override public String description() { return "Open the MelonCore administrator dashboard"; }
            @Override public String usage() { return "/melon admin"; }
            @Override public String permission() { return "meloncore.admin.gui"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                dashboards.openAdminDashboard((Player) sender);
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "reload"; }
            @Override public String description() { return "Validate and hot-reload all MelonCore YAML configurations"; }
            @Override public String usage() { return "/melon reload"; }
            @Override public String permission() { return "meloncore.reload"; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                ValidationResult result = moduleManager.reloadAll(true);
                if (!result.isValid()) {
                    messages.send(sender, "reload.failed");
                    for (String err : result.errors()) {
                        messages.sendRaw(sender, "  <#FB7185>• " + err, Map.of());
                    }
                    return;
                }
                try {
                    backups.setMaxBackups(configManager.globalConfig().getInt("storage.max-backups", 10));
                    playerData.setMaxCachedEntries(configManager.globalConfig().getInt("storage.player-cache-limit", 500));
                    messages.load();
                    dashboards.reloadGuiConfig();
                } catch (IOException ex) {
                    getLogger().log(Level.WARNING, "[MelonCore] Failed reloading messages.yml", ex);
                }
                auditLog.record(sender instanceof Player p ? p.getUniqueId() : null, sender.getName(),
                        "core", "reload", "all", "ok");
                messages.send(sender, "reload.success");
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "setup"; }
            @Override public String description() { return "Open the interactive first-install setup wizard"; }
            @Override public String usage() { return "/melon setup"; }
            @Override public String permission() { return "meloncore.setup"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                setupWizard.openWizard((Player) sender);
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "modules"; }
            @Override public String description() { return "List all MelonCore modules and their live states"; }
            @Override public String usage() { return "/melon modules"; }
            @Override public String permission() { return "meloncore.use"; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                messages.sendRaw(sender, "<prefix><#5CE65C>Modules (" + moduleManager.infos().size() + "):", Map.of());
                for (MelonModuleInfo info : moduleManager.infos()) {
                    messages.sendRaw(sender, "  <#E5E7EB>" + info.id() + " <#9CA3AF>[" + info.state() + "] - " + info.description(), Map.of());
                }
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "backup"; }
            @Override public String description() { return "Create or list MelonCore data backups"; }
            @Override public String usage() { return "/melon backup [create|list]"; }
            @Override public String permission() { return "meloncore.backup"; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                String action = args.length == 0 ? "create" : args[0].toLowerCase();
                if ("list".equals(action)) {
                    try {
                        List<Path> list = backups.listBackups();
                        messages.sendRaw(sender, "<prefix><#5CE65C>Backups (" + list.size() + "):", Map.of());
                        for (Path p : list) {
                            messages.sendRaw(sender, "  <#E5E7EB>• " + p.getFileName(), Map.of());
                        }
                    } catch (IOException ex) {
                        messages.sendRaw(sender, "<prefix><#FB7185>Failed listing backups: " + ex.getMessage(), Map.of());
                    }
                    return;
                }
                scheduler.runAsync(() -> {
                    try {
                        playerData.saveAllCached();
                        storage.flushAll(5, TimeUnit.SECONDS);
                        Path created = backups.createBackup("manual");
                        auditLog.record(sender instanceof Player p ? p.getUniqueId() : null, sender.getName(),
                                "core", "backup", created.getFileName().toString(), "manual");
                        messages.sendRaw(sender, "<prefix><#5CE65C>Backup created: <#E5E7EB>" + created.getFileName(), Map.of());
                    } catch (IOException ex) {
                        messages.sendRaw(sender, "<prefix><#FB7185>Backup failed: " + ex.getMessage(), Map.of());
                    }
                });
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String[] args) {
                return args.length <= 1 ? List.of("create", "list") : List.of();
            }
        });

        commands.registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "version"; }
            @Override public List<String> aliases() { return List.of("ver", "info"); }
            @Override public String description() { return "Display MelonCore version, platform, and API info"; }
            @Override public String usage() { return "/melon version"; }
            @Override public String permission() { return "meloncore.use"; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                messages.sendRaw(sender,
                        "<prefix><#5CE65C>MelonCore <#E5E7EB>v" + getPluginMeta().getVersion()
                                + " <#9CA3AF>| API <#E5E7EB>" + MelonCoreAPI.API_VERSION
                                + " <#9CA3AF>| Platform <#E5E7EB>" + (scheduler.isFolia() ? "Folia" : "Paper/Purpur"),
                        Map.of());
            }
        });
    }

    public ModuleManager moduleManager() { return moduleManager; }
    public ConfigManager configManager() { return configManager; }
    public MessageService messageService() { return messages; }
    public PermissionService permissionService() { return permissions; }
    public GuiEngine guiEngine() { return gui; }
    public CommandRegistry commandRegistry() { return commands; }
    public AuditLogService auditLogService() { return auditLog; }
    public ServiceRegistry serviceRegistry() { return services; }
    public PlatformScheduler platformScheduler() { return scheduler; }
    public SetupWizardService setupWizardService() { return setupWizard; }
    public IntegrationManager integrationManager() { return integrations; }
    public DashboardNavigationFacade dashboards() { return dashboards; }
}
