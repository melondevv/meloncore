package dev.melondev.meloncore.plugin;

import dev.melondev.meloncore.api.MelonCoreAPI;
import dev.melondev.meloncore.api.module.MelonModuleInfo;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.CustomContentService;
import dev.melondev.meloncore.api.service.KitService;
import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.api.service.RestrictionService;
import dev.melondev.meloncore.api.service.StatsService;
import dev.melondev.meloncore.api.service.TeleportService;
import dev.melondev.meloncore.api.service.WorldRuleService;
import dev.melondev.meloncore.core.module.ModuleManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;

import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

final class MelonCoreApiImpl implements MelonCoreAPI {

    private final String pluginVersion;
    private final PlatformScheduler scheduler;
    private final ModuleManager moduleManager;
    private final ServiceRegistry services;

    MelonCoreApiImpl(String pluginVersion, PlatformScheduler scheduler, ModuleManager moduleManager, ServiceRegistry services) {
        this.pluginVersion = Objects.requireNonNull(pluginVersion, "pluginVersion");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.moduleManager = Objects.requireNonNull(moduleManager, "moduleManager");
        this.services = Objects.requireNonNull(services, "services");
    }

    @Override public String pluginVersion() { return pluginVersion; }
    @Override public boolean isFolia() { return scheduler.isFolia(); }
    @Override public Collection<MelonModuleInfo> modules() { return moduleManager.infos(); }
    @Override public Optional<MelonModuleInfo> module(String id) { return moduleManager.info(id); }
    @Override public <T> Optional<T> service(Class<T> serviceType) { return services.find(serviceType); }
    @Override public Optional<CombatService> combat() { return services.find(CombatService.class); }
    @Override public Optional<TeleportService> teleport() { return services.find(TeleportService.class); }
    @Override public Optional<KitService> kits() { return services.find(KitService.class); }
    @Override public Optional<StatsService> stats() { return services.find(StatsService.class); }
    @Override public Optional<CustomContentService> customContent() { return services.find(CustomContentService.class); }
    @Override public Optional<RestrictionService> restrictions() { return services.find(RestrictionService.class); }
    @Override public Optional<ModerationService> moderation() { return services.find(ModerationService.class); }
    @Override public Optional<WorldRuleService> worldRules() { return services.find(WorldRuleService.class); }
}
