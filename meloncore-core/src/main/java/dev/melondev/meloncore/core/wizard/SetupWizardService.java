package dev.melondev.meloncore.core.wizard;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.ModuleManager;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.Map;
import java.util.Objects;

/**
 * Interactive first-install setup wizard offering safe presets, optional integration overview,
 * and zero destructive defaults so administrators can configure MelonCore cleanly in-game.
 */
public class SetupWizardService {

    private final ConfigManager configManager;
    private final ModuleManager moduleManager;
    private final MessageService messages;
    private final GuiEngine guiEngine;
    private final AuditLogService auditLog;

    public SetupWizardService(
            ConfigManager configManager,
            ModuleManager moduleManager,
            MessageService messages,
            GuiEngine guiEngine,
            AuditLogService auditLog
    ) {
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.moduleManager = Objects.requireNonNull(moduleManager, "moduleManager");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.guiEngine = Objects.requireNonNull(guiEngine, "guiEngine");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
    }

    public boolean isCompleted() {
        return configManager.globalConfig().getBoolean("setup.completed", false);
    }

    public void openWizard(Player admin) {
        guiEngine.open(admin, new WizardMenu());
    }

    private final class WizardMenu extends MelonMenu {

        WizardMenu() {
            super(4, messages.parse("<#1B1F24>MelonCore <#5CE65C>Setup Wizard"), "meloncore.setup");
        }

        @Override
        protected void populate(Player viewer, Inventory inventory) {
            fillFrame(inventory);

            boolean metricsEnabled = configManager.globalConfig().getBoolean("metrics.enabled", false);
            boolean updatesEnabled = configManager.globalConfig().getBoolean("updates.check-enabled", false);
            boolean combatEnabled = configManager.isModuleEnabled("combat");
            boolean defensiveEnabled = configManager.isModuleEnabled("defensive");

            setButton(10, ItemBuilder.of(Material.DIAMOND_SWORD)
                    .name(messages, "<#5CE65C>SMP Combat Preset")
                    .loreLine(messages, "<#E5E7EB>Combat Module: " + (combatEnabled ? "<#5CE65C>Enabled" : "<#FB7185>Disabled"))
                    .loreLine(messages, "<#9CA3AF>Click to toggle combat tagging & logout rules")
                    .build(), "meloncore.setup", event -> {
                configManager.updateModuleSetting("combat", "enabled", !combatEnabled);
                moduleManager.reloadAll(false);
                auditLog.record(viewer.getUniqueId(), viewer.getName(), "setup", "toggle-combat", "combat", String.valueOf(!combatEnabled));
                playClickSound(viewer);
                render(viewer, inventory);
            });

            setButton(12, ItemBuilder.of(Material.SHIELD)
                    .name(messages, "<#5CE65C>Defensive Protections")
                    .loreLine(messages, "<#E5E7EB>Defensive Module: " + (defensiveEnabled ? "<#5CE65C>Enabled" : "<#FB7185>Disabled"))
                    .loreLine(messages, "<#9CA3AF>Includes LOS Anti-Freecam, Anti-Alt & Paper Anti-Xray check")
                    .loreLine(messages, "<#9CA3AF>Click to toggle")
                    .build(), "meloncore.setup", event -> {
                configManager.updateModuleSetting("defensive", "enabled", !defensiveEnabled);
                moduleManager.reloadAll(false);
                auditLog.record(viewer.getUniqueId(), viewer.getName(), "setup", "toggle-defensive", "defensive", String.valueOf(!defensiveEnabled));
                playClickSound(viewer);
                render(viewer, inventory);
            });

            setButton(14, ItemBuilder.of(Material.BELL)
                    .name(messages, "<#5CE65C>Optional Update Checker")
                    .loreLine(messages, "<#E5E7EB>Status: " + (updatesEnabled ? "<#5CE65C>Enabled" : "<#9CA3AF>Disabled (Default)"))
                    .loreLine(messages, "<#9CA3AF>Checks GitHub Releases asynchronously on startup")
                    .build(), "meloncore.setup", event -> {
                configManager.updateGlobalSetting("updates.check-enabled", !updatesEnabled);
                auditLog.record(viewer.getUniqueId(), viewer.getName(), "setup", "toggle-updates", "updates", String.valueOf(!updatesEnabled));
                playClickSound(viewer);
                render(viewer, inventory);
            });

            setButton(16, ItemBuilder.of(Material.BOOK)
                    .name(messages, "<#5CE65C>Anonymous Metrics (Opt-In)")
                    .loreLine(messages, "<#E5E7EB>Status: " + (metricsEnabled ? "<#5CE65C>Enabled" : "<#9CA3AF>Disabled (Default)"))
                    .loreLine(messages, "<#9CA3AF>Never collects player data or credentials")
                    .build(), "meloncore.setup", event -> {
                configManager.updateGlobalSetting("metrics.enabled", !metricsEnabled);
                auditLog.record(viewer.getUniqueId(), viewer.getName(), "setup", "toggle-metrics", "metrics", String.valueOf(!metricsEnabled));
                playClickSound(viewer);
                render(viewer, inventory);
            });

            setButton(22, ItemBuilder.of(Material.EMERALD_BLOCK)
                    .name(messages, "<#5CE65C><bold>Complete Setup")
                    .loreLine(messages, "<#9CA3AF>Mark first-install setup finished")
                    .loreLine(messages, "<#9CA3AF>You can re-run /melon setup at any time")
                    .build(), "meloncore.setup", event -> {
                configManager.updateGlobalSetting("setup.completed", true);
                auditLog.record(viewer.getUniqueId(), viewer.getName(), "setup", "complete", "global", "completed=true");
                playSuccessSound(viewer);
                viewer.closeInventory();
                messages.sendRaw(viewer, "<prefix><#5CE65C>MelonCore setup completed! Use <#E5E7EB>/melon admin<#5CE65C> anytime to adjust settings.", Map.of());
            });

            setButton(31, closeButton(messages), event -> {
                playClickSound(viewer);
                viewer.closeInventory();
            });
        }
    }
}
