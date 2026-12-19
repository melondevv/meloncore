package dev.melondev.meloncore.core.module;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.command.CooldownTracker;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Scoped runtime context handed to each {@link MelonModule}, providing access to core services
 * plus automatic tracking of module-owned listeners and scheduled handles for guaranteed cleanup.
 */
public final class ModuleContext {

    private final String moduleId;
    private final JavaPlugin plugin;
    private final Path dataRoot;
    private final PlatformScheduler scheduler;
    private final YamlFileStore storage;
    private final PlayerDataRepository playerData;
    private final BackupManager backups;
    private final MigrationRegistry migrations;
    private final ConfigManager configManager;
    private final MessageService messages;
    private final PermissionService permissions;
    private final CommandRegistry commands;
    private final CooldownTracker cooldowns;
    private final GuiEngine gui;
    private final AuditLogService auditLog;
    private final ServiceRegistry services;
    private final Logger logger;

    private final java.util.Set<Listener> ownedListeners = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Set<ScheduledHandle> ownedTasks = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public ModuleContext(
            String moduleId,
            JavaPlugin plugin,
            Path dataRoot,
            PlatformScheduler scheduler,
            YamlFileStore storage,
            PlayerDataRepository playerData,
            BackupManager backups,
            MigrationRegistry migrations,
            ConfigManager configManager,
            MessageService messages,
            PermissionService permissions,
            CommandRegistry commands,
            CooldownTracker cooldowns,
            GuiEngine gui,
            AuditLogService auditLog,
            ServiceRegistry services,
            Logger logger
    ) {
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
        this.plugin = plugin;
        this.dataRoot = Objects.requireNonNull(dataRoot, "dataRoot");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.playerData = Objects.requireNonNull(playerData, "playerData");
        this.backups = Objects.requireNonNull(backups, "backups");
        this.migrations = Objects.requireNonNull(migrations, "migrations");
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.cooldowns = Objects.requireNonNull(cooldowns, "cooldowns");
        this.gui = Objects.requireNonNull(gui, "gui");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.services = Objects.requireNonNull(services, "services");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public String moduleId() { return moduleId; }
    public JavaPlugin plugin() { return plugin; }
    public Path dataRoot() { return dataRoot; }
    public Path dataDir() { return dataRoot.resolve("data"); }
    public PlatformScheduler scheduler() { return scheduler; }
    public YamlFileStore storage() { return storage; }
    public PlayerDataRepository playerData() { return playerData; }
    public BackupManager backups() { return backups; }
    public MigrationRegistry migrations() { return migrations; }
    public ConfigManager configManager() { return configManager; }
    public YamlConfiguration config() { return configManager.moduleConfig(moduleId); }
    public MessageService messages() { return messages; }
    public PermissionService permissions() { return permissions; }
    public CommandRegistry commands() { return commands; }
    public CooldownTracker cooldowns() { return cooldowns; }
    public GuiEngine gui() { return gui; }
    public AuditLogService auditLog() { return auditLog; }
    public ServiceRegistry services() { return services; }
    public Logger logger() { return logger; }

    public void registerListener(Listener listener) {
        Objects.requireNonNull(listener, "listener");
        if (plugin != null && plugin.getServer() != null) {
            plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        }
        ownedListeners.add(listener);
    }

    public ScheduledHandle track(ScheduledHandle handle) {
        ownedTasks.removeIf(ScheduledHandle::isCancelled);
        if (handle != null && !handle.isCancelled()) {
            ownedTasks.add(handle);
        }
        return handle;
    }

    public void cleanupOwnedResources() {
        for (ScheduledHandle handle : ownedTasks) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // Best effort cleanup
            }
        }
        ownedTasks.clear();

        for (Listener listener : ownedListeners) {
            try {
                HandlerList.unregisterAll(listener);
            } catch (Throwable ignored) {
                // Best effort cleanup
            }
        }
        ownedListeners.clear();
    }
}
