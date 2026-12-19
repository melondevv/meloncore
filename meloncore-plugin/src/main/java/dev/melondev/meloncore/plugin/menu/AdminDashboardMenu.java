package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.api.module.MelonModuleInfo;
import dev.melondev.meloncore.api.module.ModuleState;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.ConfirmMenu;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.gui.PagedMenu;
import dev.melondev.meloncore.core.gui.SettingsEditorMenu;
import dev.melondev.meloncore.core.message.MessageService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Admin dashboard (/melon admin) listing every registered module in a searchable PagedMenu
 * alongside a quick-actions row. Left-click edits live YAML settings; right-click toggles
 * the module behind a ConfirmMenu.
 */
public final class AdminDashboardMenu extends PagedMenu<MelonModuleInfo> {

    private static final String DEFAULT_TITLE = "<#1B1F24>Admin <#5CE65C>Dashboard";
    private final DashboardNavigationFacade facade;

    public AdminDashboardMenu(DashboardNavigationFacade facade) {
        super(facade.messages().parse(
                        facade.settings().title("menus.admin.title", DEFAULT_TITLE)),
                DashboardPermissions.ADMIN_DASHBOARD, facade.messages(), facade.guiEngine());
        this.facade = facade;
    }

    @Override
    protected boolean supportsSearch() {
        return true;
    }

    @Override
    protected List<MelonModuleInfo> loadItems(Player viewer, String filterQuery) {
        registerQuickActions(viewer);
        List<MelonModuleInfo> modules = new ArrayList<>(facade.moduleManager().infos());
        modules.sort(Comparator.comparing(MelonModuleInfo::id, String.CASE_INSENSITIVE_ORDER));
        String query = filterQuery == null ? "" : filterQuery.toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return modules;
        }
        return modules.stream()
                .filter(info -> contains(info.id(), query)
                        || contains(info.displayName(), query)
                        || contains(info.description(), query))
                .toList();
    }

    @Override
    protected Button renderEntry(Player viewer, MelonModuleInfo info) {
        GuiSettings settings = facade.settings();
        MessageService messages = facade.messages();
        Material fallback = settings.icon("menus.admin-module.icons.fallback", Material.BOOK);
        Material iconMaterial = settings.icon("menus.admin-module.icons." + info.id(), fallback);
        String stateColor = switch (info.state()) {
            case ENABLED -> "<#5CE65C>";
            case FAILED -> "<#FB7185>";
            case DISABLED -> "<#9CA3AF>";
            case LOADED, REGISTERED -> "<#FBBF24>";
        };
        boolean enabled = false;
        try {
            enabled = facade.configManager().isModuleEnabled(info.id());
        } catch (Throwable ignored) {
            enabled = info.state() == ModuleState.ENABLED;
        }
        ItemStack icon = ItemBuilder.of(iconMaterial)
                .name(messages, "<#5CE65C>" + DashboardText.escape(info.displayName())
                        + " <#9CA3AF>(" + DashboardText.escape(info.id()) + ")")
                .loreLine(messages, "<#E5E7EB>" + DashboardText.escape(info.description()))
                .loreLine(messages, "<#9CA3AF>State: " + stateColor + info.state())
                .loreLine(messages, "<#9CA3AF>Left-click: edit live YAML settings")
                .loreLine(messages, "<#9CA3AF>Right-click: " + (enabled ? "disable" : "enable") + " module")
                .glow(info.state() == ModuleState.ENABLED)
                .build();
        return new Button(icon, DashboardPermissions.ADMIN_DASHBOARD, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                    DashboardPermissions.ADMIN_DASHBOARD)) {
                return;
            }
            if (event.isRightClick()) {
                openToggleConfirm(viewer, info);
            } else {
                openSettingsEditor(viewer, info);
            }
        });
    }

    @Override
    protected Runnable backAction(Player viewer) {
        return null;
    }

    private void registerQuickActions(Player viewer) {
        GuiSettings settings = facade.settings();
        MessageService messages = facade.messages();
        Set<Integer> used = new HashSet<>();

        int worldsSlot = MenuLayout.reserve(used,
                settings.slot("menus.admin.slots.worlds", 2), 2);
        setButton(worldsSlot, ItemBuilder.of(settings.icon("menus.admin.icons.worlds", Material.GRASS_BLOCK))
                .name(messages, "<#5CE65C>World Management")
                .loreLine(messages, "<#E5E7EB>Open SMP world controls")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/melon world")
                .build(), DashboardPermissions.WORLD_ADMIN, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                    DashboardPermissions.WORLD_ADMIN)) {
                return;
            }
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "melon world");
        });

        int reloadSlot = MenuLayout.reserve(used,
                settings.slot("menus.admin.slots.reload", 3), 3);
        setButton(reloadSlot, ItemBuilder.of(settings.icon("menus.admin.icons.reload", Material.REPEATER))
                .name(messages, "<#5CE65C>Reload All Configs")
                .loreLine(messages, "<#E5E7EB>Validate and hot-reload every YAML file")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/melon reload")
                .build(), DashboardPermissions.RELOAD, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                    DashboardPermissions.RELOAD)) {
                return;
            }
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "melon reload");
        });

        int backupSlot = MenuLayout.reserve(used,
                settings.slot("menus.admin.slots.backup", 4), 4);
        setButton(backupSlot, ItemBuilder.of(settings.icon("menus.admin.icons.backup", Material.CHEST))
                .name(messages, "<#5CE65C>Create Backup")
                .loreLine(messages, "<#E5E7EB>Snapshot all MelonCore data into a zip backup")
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/melon backup create")
                .build(), DashboardPermissions.BACKUP, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                    DashboardPermissions.BACKUP)) {
                return;
            }
            playClickSound(viewer);
            DashboardFeedback.runCommand(viewer, "melon backup create");
        });

        int setupSlot = MenuLayout.reserve(used,
                settings.slot("menus.admin.slots.setup", 5), 5);
        boolean setupCompleted = false;
        try {
            setupCompleted = facade.setupWizard().isCompleted();
        } catch (Throwable ignored) {
            setupCompleted = false;
        }
        setButton(setupSlot, ItemBuilder.of(settings.icon("menus.admin.icons.setup", Material.EMERALD))
                .name(messages, "<#5CE65C>Setup Wizard")
                .loreLine(messages, "<#E5E7EB>Completed: " + (setupCompleted ? "<#5CE65C>Yes" : "<#FBBF24>No"))
                .loreLine(messages, "<#9CA3AF>Command: <#34D399>/melon setup")
                .loreLine(messages, "<#9CA3AF>Click to open")
                .build(), DashboardPermissions.SETUP, event -> {
            if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                    DashboardPermissions.SETUP)) {
                return;
            }
            playClickSound(viewer);
            viewer.closeInventory();
            facade.setupWizard().openWizard(viewer);
        });

        int integrationsSlot = MenuLayout.reserve(used,
                settings.slot("menus.admin.slots.integrations", 6), 6);
        ItemBuilder integrations = ItemBuilder.of(
                        settings.icon("menus.admin.icons.integrations", Material.COMPARATOR))
                .name(messages, "<#5CE65C>Integrations Status")
                .loreLine(messages, "<#9CA3AF>Optional third-party bridges");
        Map<String, Boolean> statuses = facade.integrationStatuses();
        if (statuses.isEmpty()) {
            integrations.loreLine(messages, "<#9CA3AF>No integrations reported active");
        } else {
            statuses.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                    .forEach(entry -> integrations.loreLine(messages,
                            "<#E5E7EB>" + DashboardText.escape(entry.getKey()) + " <#9CA3AF>» "
                                    + (Boolean.TRUE.equals(entry.getValue())
                                    ? "<#5CE65C>Active"
                                    : "<#9CA3AF>Inactive")));
        }
        integrations.loreLine(messages, "<#9CA3AF>Click to refresh");
        setButton(integrationsSlot, integrations.build(), DashboardPermissions.ADMIN_DASHBOARD, event -> {
            playClickSound(viewer);
            facade.guiEngine().open(viewer, this);
        });
    }

    private void openSettingsEditor(Player viewer, MelonModuleInfo info) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                DashboardPermissions.ADMIN_SETTINGS)) {
            return;
        }
        playClickSound(viewer);
        SettingsEditorMenu editor = new SettingsEditorMenu(
                info.id(),
                facade.configManager(),
                messages,
                facade.guiEngine(),
                facade.auditLog(),
                () -> facade.moduleManager().reloadAll(false),
                () -> facade.guiEngine().open(viewer, this)
        );
        facade.guiEngine().open(viewer, editor);
    }

    private void openToggleConfirm(Player viewer, MelonModuleInfo info) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                DashboardPermissions.ADMIN_SETTINGS)) {
            return;
        }
        boolean currentlyEnabled;
        try {
            currentlyEnabled = facade.configManager().isModuleEnabled(info.id());
        } catch (Throwable ignored) {
            currentlyEnabled = info.state() == ModuleState.ENABLED;
        }
        boolean targetEnabled = !currentlyEnabled;
        playClickSound(viewer);
        String displayName = DashboardText.escape(info.displayName());
        ConfirmMenu confirm = new ConfirmMenu(
                messages,
                DashboardPermissions.ADMIN_SETTINGS,
                (targetEnabled ? "Enable " : "Disable ") + displayName,
                List.of(
                        "Module: " + DashboardText.escape(info.id()),
                        "Current: " + (currentlyEnabled ? "enabled" : "disabled"),
                        "New: " + (targetEnabled ? "enabled" : "disabled")
                ),
                () -> applyModuleToggle(viewer, info, targetEnabled),
                () -> facade.guiEngine().open(viewer, this)
        );
        facade.guiEngine().open(viewer, confirm);
    }

    private void applyModuleToggle(Player viewer, MelonModuleInfo info, boolean enable) {
        MessageService messages = facade.messages();
        if (!DashboardFeedback.require(facade.permissions(), messages, viewer,
                DashboardPermissions.ADMIN_SETTINGS)) {
            return;
        }
        ValidationResult result;
        try {
            result = facade.configManager().updateModuleSetting(info.id(), "enabled", enable);
        } catch (Throwable ex) {
            playErrorSound(viewer);
            messages.sendRaw(viewer, "<prefix><#FB7185>Failed updating module: "
                    + DashboardText.escape(ex.getMessage()), Map.of());
            facade.guiEngine().open(viewer, this);
            return;
        }
        if (result == null || !result.isValid()) {
            playErrorSound(viewer);
            if (result != null) {
                for (String error : result.errors()) {
                    messages.sendRaw(viewer, "<prefix><#FB7185>" + DashboardText.escape(error), Map.of());
                }
            }
            facade.guiEngine().open(viewer, this);
            return;
        }
        facade.moduleManager().reloadAll(false);
        facade.auditLog().record(
                viewer.getUniqueId(),
                viewer.getName(),
                "gui",
                enable ? "enable-module" : "disable-module",
                info.id(),
                "enabled=" + enable
        );
        playSuccessSound(viewer);
        messages.sendRaw(viewer, "<prefix><#5CE65C>Module <#E5E7EB>"
                + DashboardText.escape(info.id()) + "<#5CE65C> "
                + (enable ? "enabled" : "disabled") + ".", Map.of());
        facade.guiEngine().open(viewer, this);
    }

    private static boolean contains(String value, String lowerQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }
}
