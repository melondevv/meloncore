package dev.melondev.meloncore.core.module;

import dev.melondev.meloncore.api.event.MelonConfigReloadEvent;
import dev.melondev.meloncore.api.module.MelonModuleInfo;
import dev.melondev.meloncore.api.module.ModuleState;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Deterministic module lifecycle controller handling ordered registration, enabling,
 * staged validation + rollback reload, and guaranteed reverse-order resource cleanup.
 */
public class ModuleManager {

    private final ConfigManager configManager;
    private final Function<String, ModuleContext> contextFactory;
    private final Logger logger;

    private final Map<String, MelonModule> modules = new LinkedHashMap<>();
    private final Map<String, ModuleState> states = new LinkedHashMap<>();
    private final Map<String, ModuleContext> contexts = new LinkedHashMap<>();

    public ModuleManager(
            ConfigManager configManager,
            Function<String, ModuleContext> contextFactory,
            Logger logger
    ) {
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.contextFactory = Objects.requireNonNull(contextFactory, "contextFactory");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public void register(MelonModule module) {
        Objects.requireNonNull(module, "module");
        String id = module.id();
        if (modules.containsKey(id)) {
            throw new IllegalStateException("Duplicate module id: " + id);
        }
        modules.put(id, module);
        states.put(id, ModuleState.REGISTERED);
        configManager.registerModuleValidator(id, module::validateConfig);
    }

    public Collection<String> moduleIds() {
        return Collections.unmodifiableSet(modules.keySet());
    }

    public void enableAll() {
        for (MelonModule module : modules.values()) {
            String id = module.id();
            ModuleContext ctx = contexts.computeIfAbsent(id, contextFactory);
            try {
                module.onLoad(ctx);
                states.put(id, ModuleState.LOADED);
                if (!configManager.isModuleEnabled(id)) {
                    states.put(id, ModuleState.DISABLED);
                    continue;
                }
                module.onEnable(ctx);
                states.put(id, ModuleState.ENABLED);
                logger.info("[MelonCore] Enabled module: " + module.displayName() + " (" + id + ")");
            } catch (Throwable ex) {
                states.put(id, ModuleState.FAILED);
                ctx.cleanupOwnedResources();
                logger.log(Level.SEVERE, "[MelonCore] Failed to enable module '" + id + "'", ex);
            }
        }
    }

    public ValidationResult reloadAll(boolean fireEvent) {
        ValidationResult validation = configManager.stagedReload(modules.keySet());
        List<String> reloaded = new ArrayList<>();
        if (!validation.isValid()) {
            if (fireEvent && Bukkit.getServer() != null) {
                Bukkit.getPluginManager().callEvent(new MelonConfigReloadEvent(false, List.of(), validation.errors()));
            }
            return validation;
        }

        for (MelonModule module : modules.values()) {
            String id = module.id();
            boolean shouldEnable = configManager.isModuleEnabled(id);
            ModuleState current = states.getOrDefault(id, ModuleState.DISABLED);
            ModuleContext ctx = contexts.computeIfAbsent(id, contextFactory);

            try {
                if (shouldEnable && current == ModuleState.ENABLED) {
                    module.onReload(configManager.moduleConfig(id));
                    reloaded.add(id);
                } else if (shouldEnable) {
                    try {
                        module.onEnable(ctx);
                        states.put(id, ModuleState.ENABLED);
                        reloaded.add(id);
                    } catch (Throwable enableEx) {
                        ctx.cleanupOwnedResources();
                        states.put(id, ModuleState.FAILED);
                        throw enableEx;
                    }
                } else if (current == ModuleState.ENABLED) {
                    try {
                        module.onDisable();
                    } finally {
                        ctx.cleanupOwnedResources();
                        states.put(id, ModuleState.DISABLED);
                    }
                    reloaded.add(id);
                }
            } catch (Throwable ex) {
                logger.log(Level.SEVERE, "[MelonCore] Error reloading module '" + id + "'", ex);
                validation.error("[" + id + "] Runtime reload error: " + ex.getMessage());
            }
        }

        if (fireEvent && Bukkit.getServer() != null) {
            Bukkit.getPluginManager().callEvent(new MelonConfigReloadEvent(validation.isValid(), reloaded, validation.errors()));
        }
        return validation;
    }

    public void disableAll() {
        List<MelonModule> reverse = new ArrayList<>(modules.values());
        Collections.reverse(reverse);
        for (MelonModule module : reverse) {
            String id = module.id();
            if (states.get(id) == ModuleState.ENABLED) {
                try {
                    module.onDisable();
                } catch (Throwable ex) {
                    logger.log(Level.SEVERE, "[MelonCore] Error disabling module '" + id + "'", ex);
                } finally {
                    ModuleContext ctx = contexts.get(id);
                    if (ctx != null) {
                        ctx.cleanupOwnedResources();
                    }
                }
            } else {
                ModuleContext ctx = contexts.get(id);
                if (ctx != null) {
                    ctx.cleanupOwnedResources();
                }
            }
            states.put(id, ModuleState.DISABLED);
        }
    }

    public Collection<MelonModuleInfo> infos() {
        List<MelonModuleInfo> list = new ArrayList<>(modules.size());
        for (MelonModule m : modules.values()) {
            list.add(new MelonModuleInfo(m.id(), m.displayName(), m.description(),
                    states.getOrDefault(m.id(), ModuleState.REGISTERED)));
        }
        return Collections.unmodifiableList(list);
    }

    public Optional<MelonModuleInfo> info(String id) {
        MelonModule m = modules.get(id);
        if (m == null) {
            return Optional.empty();
        }
        return Optional.of(new MelonModuleInfo(m.id(), m.displayName(), m.description(),
                states.getOrDefault(id, ModuleState.REGISTERED)));
    }

    public Optional<MelonModule> module(String id) {
        return Optional.ofNullable(modules.get(id));
    }
}
