package dev.melondev.meloncore.plugin.menu;

import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Loads configurable dashboard titles, icons, and slots from {@code modules/gui.yml},
 * layering the server's file over the bundled defaults and falling back safely on bad values.
 */
public final class GuiSettings {

    private static final Logger LOGGER = Logger.getLogger("MelonCore");
    private static final int MAX_SLOT = 53;

    private final YamlConfiguration config;

    private GuiSettings(YamlConfiguration config) {
        this.config = config;
    }

    /**
     * Loads bundled defaults first, then overlays {@code modules/gui.yml} if present.
     * Malformed YAML is ignored with a warning so dashboards stay usable with safe defaults.
     */
    public static GuiSettings load(Path guiConfigPath) {
        YamlConfiguration merged = loadBundledDefaults();
        if (guiConfigPath != null && Files.isRegularFile(guiConfigPath)) {
            try {
                String raw = Files.readString(guiConfigPath, StandardCharsets.UTF_8);
                YamlConfiguration overlay = new YamlConfiguration();
                overlay.loadFromString(raw);
                for (String key : overlay.getKeys(true)) {
                    if (!overlay.isConfigurationSection(key)) {
                        merged.set(key, overlay.get(key));
                    }
                }
            } catch (IOException | InvalidConfigurationException ex) {
                LOGGER.log(Level.WARNING, "[MelonCore/GUI] Could not parse " + guiConfigPath
                        + "; using bundled defaults: " + ex.getMessage());
            }
        }
        return new GuiSettings(merged);
    }

    static GuiSettings fromYamlString(String yaml) throws InvalidConfigurationException {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.loadFromString(yaml == null ? "" : yaml);
        return new GuiSettings(cfg);
    }

    private static YamlConfiguration loadBundledDefaults() {
        YamlConfiguration empty = new YamlConfiguration();
        try (InputStream is = GuiSettings.class.getClassLoader().getResourceAsStream("modules/gui.yml")) {
            if (is == null) {
                return empty;
            }
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            YamlConfiguration parsed = new YamlConfiguration();
            parsed.loadFromString(raw);
            return parsed;
        } catch (IOException | InvalidConfigurationException ex) {
            LOGGER.log(Level.WARNING, "[MelonCore/GUI] Bundled modules/gui.yml is invalid; using built-in fallbacks.", ex);
            return empty;
        }
    }

    public String title(String path, String fallback) {
        String value = config.getString(path);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value;
    }

    public Material icon(String path, Material fallback) {
        String raw = config.getString(path);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        Material parsed = Material.matchMaterial(raw.trim().toUpperCase(Locale.ROOT));
        if (parsed == null || parsed == Material.AIR || parsed == Material.CAVE_AIR || parsed == Material.VOID_AIR) {
            return fallback;
        }
        try {
            if (!parsed.isItem()) {
                return fallback;
            }
        } catch (IllegalStateException | ExceptionInInitializerError | NoClassDefFoundError ignored) {
            // Pure unit-test environment without Paper RegistryAccess bootstrap
        }
        return parsed;
    }

    public int slot(String path, int fallback) {
        if (!config.contains(path)) {
            return fallback;
        }
        int value = config.getInt(path, fallback);
        if (value < 0 || value > MAX_SLOT) {
            return fallback;
        }
        return value;
    }

    public List<Integer> slots(String path, List<Integer> fallback) {
        List<Integer> raw = config.getIntegerList(path);
        if (raw.isEmpty()) {
            return List.copyOf(fallback);
        }
        List<Integer> valid = new ArrayList<>();
        for (Integer slot : raw) {
            if (slot != null && slot >= 0 && slot <= MAX_SLOT && !valid.contains(slot)) {
                valid.add(slot);
            }
        }
        return valid.isEmpty() ? List.copyOf(fallback) : List.copyOf(valid);
    }
}
