package dev.melondev.meloncore.core.gui;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Live in-game YAML Settings Editor for any module. Validates every edit against the module's
 * config validator, saves atomically immediately on success, and records an audit entry.
 */
public final class SettingsEditorMenu extends PagedMenu<SettingsEditorMenu.SettingEntry> {

    public record SettingEntry(String key, Object value) {}

    private final String moduleId;
    private final ConfigManager configManager;
    private final AuditLogService auditLog;
    private final Runnable onApplied;
    private final Runnable onBack;

    public SettingsEditorMenu(
            String moduleId,
            ConfigManager configManager,
            MessageService messages,
            GuiEngine guiEngine,
            AuditLogService auditLog,
            Runnable onApplied,
            Runnable onBack
    ) {
        super(messages.parse("<#1B1F24>Settings: <#5CE65C>" + moduleId),
                "meloncore.admin.settings", messages, guiEngine);
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.onApplied = onApplied == null ? () -> {} : onApplied;
        this.onBack = onBack;
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return onBack;
    }

    @Override
    protected List<SettingEntry> loadItems(Player viewer, String filterQuery) {
        YamlConfiguration cfg = configManager.moduleConfig(moduleId);
        String q = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
        List<SettingEntry> entries = new ArrayList<>();
        for (String key : cfg.getKeys(true)) {
            if (cfg.isConfigurationSection(key) || "schema-version".equals(key)) {
                continue;
            }
            if (!q.isEmpty() && !key.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            entries.add(new SettingEntry(key, cfg.get(key)));
        }
        return entries;
    }

    @Override
    protected Button renderEntry(Player viewer, SettingEntry entry) {
        Object val = entry.value();
        Material icon;
        String hint;
        if (val instanceof Boolean b) {
            icon = b ? Material.LIME_DYE : Material.GRAY_DYE;
            hint = "<#9CA3AF>Click to toggle boolean";
        } else if (val instanceof Number) {
            icon = Material.REPEATER;
            hint = "<#9CA3AF>Click to enter new numeric value";
        } else if (val instanceof String) {
            icon = Material.NAME_TAG;
            hint = "<#9CA3AF>Click to enter new text value";
        } else {
            icon = Material.WRITABLE_BOOK;
            hint = "<#9CA3AF>Complex value (edit in modules/" + moduleId + ".yml)";
        }

        ItemBuilder builder = ItemBuilder.of(icon)
                .name(messages, "<#5CE65C>" + entry.key())
                .loreLine(messages, "<#E5E7EB>Value: <#34D399>" + String.valueOf(val))
                .loreLine(messages, hint);

        return new Button(builder.build(), "meloncore.admin.settings", event -> {
            if (val instanceof Boolean b) {
                applyChange(viewer, entry.key(), !b);
                guiEngine.open(viewer, this);
            } else if (val instanceof Integer || val instanceof Long) {
                viewer.closeInventory();
                guiEngine.chatInput().prompt(viewer,
                        messages.parse("<prefix><#E5E7EB>Enter integer for <#5CE65C>" + entry.key() + "<#E5E7EB> (or <#FB7185>cancel<#E5E7EB>):"),
                        30,
                        input -> {
                            try {
                                int parsed = Integer.parseInt(input);
                                applyChange(viewer, entry.key(), parsed);
                            } catch (NumberFormatException ex) {
                                messages.sendRaw(viewer, "<prefix><#FB7185>Invalid integer: " + input, Map.of());
                            }
                            guiEngine.open(viewer, this);
                        },
                        () -> guiEngine.open(viewer, this));
            } else if (val instanceof Double || val instanceof Float) {
                viewer.closeInventory();
                guiEngine.chatInput().prompt(viewer,
                        messages.parse("<prefix><#E5E7EB>Enter decimal number for <#5CE65C>" + entry.key() + "<#E5E7EB> (or <#FB7185>cancel<#E5E7EB>):"),
                        30,
                        input -> {
                            try {
                                double parsed = Double.parseDouble(input);
                                applyChange(viewer, entry.key(), parsed);
                            } catch (NumberFormatException ex) {
                                messages.sendRaw(viewer, "<prefix><#FB7185>Invalid number: " + input, Map.of());
                            }
                            guiEngine.open(viewer, this);
                        },
                        () -> guiEngine.open(viewer, this));
            } else if (val instanceof String) {
                viewer.closeInventory();
                guiEngine.chatInput().prompt(viewer,
                        messages.parse("<prefix><#E5E7EB>Enter text for <#5CE65C>" + entry.key() + "<#E5E7EB> (or <#FB7185>cancel<#E5E7EB>):"),
                        30,
                        input -> {
                            applyChange(viewer, entry.key(), input);
                            guiEngine.open(viewer, this);
                        },
                        () -> guiEngine.open(viewer, this));
            } else {
                playErrorSound(viewer);
                messages.sendRaw(viewer, "<prefix><#FBBF24>Edit list/complex setting in modules/" + moduleId + ".yml.", Map.of());
            }
        });
    }

    private void applyChange(Player viewer, String key, Object newValue) {
        ValidationResult result = configManager.updateModuleSetting(moduleId, key, newValue);
        if (!result.isValid()) {
            playErrorSound(viewer);
            for (String err : result.errors()) {
                messages.sendRaw(viewer, "<prefix><#FB7185>Validation failed: " + err, Map.of());
            }
            return;
        }
        playSuccessSound(viewer);
        auditLog.record(viewer.getUniqueId(), viewer.getName(), "settings", "update",
                moduleId + "." + key, "value=" + newValue);
        messages.sendRaw(viewer, "<prefix><#5CE65C>Saved <#E5E7EB>" + moduleId + "." + key
                + " <#9CA3AF>= <#34D399>" + newValue, Map.of());
        onApplied.run();
    }
}
