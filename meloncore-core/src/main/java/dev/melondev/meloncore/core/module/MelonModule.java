package dev.melondev.meloncore.core.module;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Polymorphic lifecycle contract implemented by every MelonCore feature module.
 */
public interface MelonModule {

    String id();

    String displayName();

    String description();

    default void onLoad(ModuleContext ctx) {}

    void onEnable(ModuleContext ctx);

    void onDisable();

    default ValidationResult validateConfig(YamlConfiguration candidate) {
        return ValidationResult.ok();
    }

    default void onReload(YamlConfiguration validatedConfig) {}
}
