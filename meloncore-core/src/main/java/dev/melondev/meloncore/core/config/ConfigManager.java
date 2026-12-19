package dev.melondev.meloncore.core.config;

import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Manages global {@code config.yml} and per-module YAML files under {@code modules/<id>.yml}.
 * Implements two-phase staged hot-reload with strict validation and automatic rollback:
 * if any candidate YAML fails syntax or domain validation, all previously active configurations
 * remain untouched.
 */
public class ConfigManager {

    public static final int GLOBAL_SCHEMA_VERSION = 1;

    private final Path dataRoot;
    private final Path modulesDir;
    private final YamlFileStore fileStore;
    private final MigrationRegistry migrationRegistry;
    private final Function<String, InputStream> resourceLookup;
    private final Logger logger;

    private volatile YamlConfiguration globalConfig = new YamlConfiguration();
    private final Map<String, YamlConfiguration> moduleConfigs = new ConcurrentHashMap<>();
    private final Map<String, Function<YamlConfiguration, ValidationResult>> validators = new ConcurrentHashMap<>();

    public ConfigManager(
            Path dataRoot,
            YamlFileStore fileStore,
            MigrationRegistry migrationRegistry,
            Function<String, InputStream> resourceLookup,
            Logger logger
    ) {
        this.dataRoot = Objects.requireNonNull(dataRoot, "dataRoot").toAbsolutePath().normalize();
        this.modulesDir = this.dataRoot.resolve("modules");
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.migrationRegistry = Objects.requireNonNull(migrationRegistry, "migrationRegistry");
        this.resourceLookup = Objects.requireNonNull(resourceLookup, "resourceLookup");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public void registerModuleValidator(String moduleId, Function<YamlConfiguration, ValidationResult> validator) {
        validators.put(Objects.requireNonNull(moduleId, "moduleId"), Objects.requireNonNull(validator, "validator"));
    }

    public Path globalConfigPath() {
        return dataRoot.resolve("config.yml");
    }

    public Path moduleConfigPath(String moduleId) {
        return modulesDir.resolve(moduleId + ".yml");
    }

    public void loadInitial(Set<String> moduleIds) throws IOException {
        Files.createDirectories(dataRoot);
        Files.createDirectories(modulesDir);

        ensureDefaultFile("config.yml", globalConfigPath());
        YamlConfiguration loadedGlobal = fileStore.loadSafe(globalConfigPath());
        mergeMissingDefaults("config.yml", loadedGlobal);
        if (migrationRegistry.migrateIfNeeded("global-config", "config.yml", loadedGlobal, GLOBAL_SCHEMA_VERSION, true)) {
            fileStore.saveSync(globalConfigPath(), loadedGlobal);
        }
        this.globalConfig = loadedGlobal;

        for (String id : moduleIds) {
            Path path = moduleConfigPath(id);
            ensureDefaultFile("modules/" + id + ".yml", path);
            YamlConfiguration yaml = fileStore.loadSafe(path);
            mergeMissingDefaults("modules/" + id + ".yml", yaml);
            if (!yaml.contains("enabled")) {
                yaml.set("enabled", true);
            }
            if (!yaml.contains("schema-version")) {
                yaml.set("schema-version", 1);
            }
            moduleConfigs.put(id, yaml);
        }
    }

    /**
     * Two-phase staged reload: parses and validates global + all module configs into a staging map first.
     * Only swaps live configs if EVERY single file passes validation; otherwise rolls back completely.
     */
    public ValidationResult stagedReload(Set<String> moduleIds) {
        ValidationResult result = ValidationResult.ok();

        YamlConfiguration candidateGlobal;
        try {
            fileStore.awaitPath(globalConfigPath(), 5, java.util.concurrent.TimeUnit.SECONDS);
            candidateGlobal = fileStore.parseStrict(globalConfigPath());
            validateGlobal(candidateGlobal, result);
        } catch (Throwable ex) {
            result.error("[config.yml] Invalid YAML or validation error: " + ex.getMessage());
            return result;
        }

        Map<String, YamlConfiguration> stagedModules = new HashMap<>();
        for (String id : moduleIds) {
            Path path = moduleConfigPath(id);
            if (!Files.exists(path)) {
                try {
                    ensureDefaultFile("modules/" + id + ".yml", path);
                } catch (IOException ex) {
                    result.error("[modules/" + id + ".yml] Could not create default config: " + ex.getMessage());
                    continue;
                }
            }
            try {
                fileStore.awaitPath(path, 5, java.util.concurrent.TimeUnit.SECONDS);
                YamlConfiguration candidate = fileStore.parseStrict(path);
                if (!candidate.isBoolean("enabled")) {
                    result.error("[modules/" + id + ".yml] Key 'enabled' must be a boolean (true/false).");
                    continue;
                }
                Function<YamlConfiguration, ValidationResult> validator = validators.get(id);
                if (validator != null) {
                    result.merge("modules/" + id + ".yml", validator.apply(candidate));
                }
                stagedModules.put(id, candidate);
            } catch (Throwable ex) {
                result.error("[modules/" + id + ".yml] Invalid YAML or validation error: " + ex.getMessage());
            }
        }

        if (!result.isValid()) {
            logger.warning("[MelonCore/Config] Staged reload rejected with " + result.errors().size()
                    + " error(s). Active configuration preserved (rolled back).");
            return result;
        }

        this.globalConfig = candidateGlobal;
        this.moduleConfigs.putAll(stagedModules);
        return result;
    }

    /**
     * Updates a single setting in a module YAML, validates it against the module validator,
     * and persists it atomically immediately (used by the in-game Settings Editor).
     */
    public ValidationResult updateModuleSetting(String moduleId, String key, Object value) {
        YamlConfiguration current = moduleConfig(moduleId);
        YamlConfiguration copy = cloneYaml(current);
        copy.set(key, value);

        ValidationResult result = ValidationResult.ok();
        if ("enabled".equals(key) && !(value instanceof Boolean)) {
            result.error("Key 'enabled' must be a boolean.");
        }
        Function<YamlConfiguration, ValidationResult> validator = validators.get(moduleId);
        if (validator != null) {
            result.merge(moduleId, validator.apply(copy));
        }
        if (!result.isValid()) {
            return result;
        }

        moduleConfigs.put(moduleId, copy);
        fileStore.saveAsync(moduleConfigPath(moduleId), copy);
        fileStore.awaitPath(moduleConfigPath(moduleId), 5, java.util.concurrent.TimeUnit.SECONDS);
        return result;
    }

    public ValidationResult updateGlobalSetting(String key, Object value) {
        YamlConfiguration copy = cloneYaml(globalConfig);
        copy.set(key, value);
        ValidationResult result = ValidationResult.ok();
        validateGlobal(copy, result);
        if (!result.isValid()) {
            return result;
        }
        this.globalConfig = copy;
        fileStore.saveAsync(globalConfigPath(), copy);
        fileStore.awaitPath(globalConfigPath(), 5, java.util.concurrent.TimeUnit.SECONDS);
        return result;
    }

    public YamlConfiguration globalConfig() {
        return globalConfig;
    }

    public YamlConfiguration moduleConfig(String moduleId) {
        return moduleConfigs.computeIfAbsent(moduleId, id -> {
            YamlConfiguration fallback = new YamlConfiguration();
            fallback.set("enabled", true);
            fallback.set("schema-version", 1);
            return fallback;
        });
    }

    public boolean isModuleEnabled(String moduleId) {
        return moduleConfig(moduleId).getBoolean("enabled", true);
    }

    private void validateGlobal(YamlConfiguration cfg, ValidationResult result) {
        int maxBackups = cfg.getInt("storage.max-backups", 10);
        if (maxBackups < 1 || maxBackups > 500) {
            result.error("[config.yml] storage.max-backups must be between 1 and 500.");
        }
        int cacheSize = cfg.getInt("storage.player-cache-limit", 500);
        if (cacheSize < 64 || cacheSize > 50000) {
            result.error("[config.yml] storage.player-cache-limit must be between 64 and 50000.");
        }
    }

    private void ensureDefaultFile(String resourcePath, Path target) throws IOException {
        if (Files.exists(target)) {
            return;
        }
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        try (InputStream is = resourceLookup.apply(resourcePath)) {
            if (is != null) {
                String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                Files.writeString(target, content, StandardCharsets.UTF_8);
            } else {
                Files.writeString(target, "schema-version: 1\nenabled: true\n", StandardCharsets.UTF_8);
            }
        }
    }

    private void mergeMissingDefaults(String resourcePath, YamlConfiguration target) {
        try (InputStream is = resourceLookup.apply(resourcePath)) {
            if (is == null) {
                return;
            }
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(is, StandardCharsets.UTF_8));
            boolean changed = false;
            for (String key : defaults.getKeys(true)) {
                if (!defaults.isConfigurationSection(key) && !target.contains(key)) {
                    target.set(key, defaults.get(key));
                    changed = true;
                }
            }
            if (changed) {
                fileStore.saveAsync(resourcePath.equals("config.yml") ? globalConfigPath() : dataRoot.resolve(resourcePath), target);
            }
        } catch (IOException ignored) {
            // Non-fatal default merge skip
        }
    }

    private static YamlConfiguration cloneYaml(YamlConfiguration source) {
        YamlConfiguration copy = new YamlConfiguration();
        try {
            copy.loadFromString(source.saveToString());
        } catch (InvalidConfigurationException ex) {
            throw new IllegalStateException("Failed cloning active YAML configuration", ex);
        }
        return copy;
    }
}
