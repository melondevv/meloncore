package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.ModuleManager;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.wizard.SetupWizardService;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DashboardMenuTest {

    private static DashboardNavigationFacade facade(Path tempDir, Map<String, Boolean> integrationStatuses) {
        GuiEngine guiEngine = mock(GuiEngine.class);
        MessageService messages = mock(MessageService.class);
        when(messages.parse(anyString())).thenAnswer(invocation -> {
            String text = invocation.getArgument(0, String.class);
            return Component.text(text == null ? "" : text);
        });
        PermissionService permissions = new PermissionService();
        ConfigManager configManager = mock(ConfigManager.class);
        when(configManager.moduleConfigPath("gui")).thenReturn(tempDir.resolve("modules/gui.yml"));
        when(configManager.isModuleEnabled(anyString())).thenReturn(true);
        ModuleManager moduleManager = mock(ModuleManager.class);
        when(moduleManager.infos()).thenReturn(List.of());
        AuditLogService auditLog = mock(AuditLogService.class);
        SetupWizardService setupWizard = mock(SetupWizardService.class);
        when(setupWizard.isCompleted()).thenReturn(false);
        ServiceRegistry services = new ServiceRegistry();
        return new DashboardNavigationFacade(
                guiEngine,
                messages,
                permissions,
                configManager,
                moduleManager,
                auditLog,
                setupWizard,
                services,
                () -> integrationStatuses
        );
    }

    @Test
    void menuPermissionsAreStrictlySeparated(@TempDir Path tempDir) {
        DashboardNavigationFacade facade = facade(tempDir, Map.of());

        assertEquals(DashboardPermissions.PLAYER_DASHBOARD,
                new PlayerDashboardMenu(facade).requiredPermission());
        assertEquals(DashboardPermissions.PLAYER_DASHBOARD,
                new PlayerDashboardMenu.PlayerCategoryMenu(facade, PlayerDashboardMenu.Category.TELEPORTATION)
                        .requiredPermission());
        assertEquals(DashboardPermissions.PLAYER_DASHBOARD,
                new PlayerDashboardMenu.PlayerSearchResultsMenu(facade).requiredPermission());
        assertEquals(DashboardPermissions.PLAYER_DASHBOARD,
                new GameplayStatusMenu(facade).requiredPermission());
        assertEquals(DashboardPermissions.PLAYER_DASHBOARD,
                new CustomItemsCatalogMenu(facade).requiredPermission());

        assertEquals(DashboardPermissions.STAFF_DASHBOARD,
                new StaffDashboardMenu(facade).requiredPermission());
        assertEquals(DashboardPermissions.STAFF_DASHBOARD,
                new StaffOnlinePlayersMenu(facade).requiredPermission());
        assertEquals(DashboardPermissions.STAFF_DASHBOARD,
                new PlayerModerationActionsMenu(facade, UUID.randomUUID(), "Target").requiredPermission());
        assertEquals(DashboardPermissions.AUDIT_VIEW,
                new StaffAuditLogMenu(facade).requiredPermission());

        assertEquals(DashboardPermissions.ADMIN_DASHBOARD,
                new AdminDashboardMenu(facade).requiredPermission());

        assertNotEquals(DashboardPermissions.PLAYER_DASHBOARD, DashboardPermissions.STAFF_DASHBOARD);
        assertNotEquals(DashboardPermissions.PLAYER_DASHBOARD, DashboardPermissions.ADMIN_DASHBOARD);
        assertNotEquals(DashboardPermissions.STAFF_DASHBOARD, DashboardPermissions.ADMIN_DASHBOARD);
    }

    @Test
    void playerPermissionNeverGrantsPrivilegedSurface() {
        PermissionService permissions = new PermissionService();
        Player player = mock(Player.class);
        when(player.hasPermission(DashboardPermissions.PLAYER_DASHBOARD)).thenReturn(true);

        assertTrue(DashboardPermissions.canOpenPlayerDashboard(permissions, player));
        assertFalse(DashboardPermissions.canOpenStaffDashboard(permissions, player));
        assertFalse(DashboardPermissions.canOpenAdminDashboard(permissions, player));
        assertFalse(DashboardPermissions.canEditAdminSettings(permissions, player));
        assertFalse(DashboardPermissions.PRIVILEGED_NODES.contains(DashboardPermissions.PLAYER_DASHBOARD));

        for (String node : DashboardPermissions.STAFF_MODERATION_NODES) {
            assertFalse(permissions.has(player, node), node + " must not be granted by player dashboard permission");
            assertFalse(DashboardPermissions.canUseModerationAction(permissions, player, node));
        }
    }

    @Test
    void moderationActionsRevalidateEachGranularNode() {
        PermissionService permissions = new PermissionService();
        Player staff = mock(Player.class);
        when(staff.hasPermission(DashboardPermissions.STAFF_DASHBOARD)).thenReturn(true);
        when(staff.hasPermission(DashboardPermissions.MOD_BAN)).thenReturn(true);
        when(staff.hasPermission(DashboardPermissions.ADMIN_SETTINGS)).thenReturn(true);

        assertTrue(DashboardPermissions.canOpenStaffDashboard(permissions, staff));
        assertFalse(DashboardPermissions.canOpenAdminDashboard(permissions, staff));
        assertTrue(DashboardPermissions.canUseModerationAction(permissions, staff, DashboardPermissions.MOD_BAN));
        assertFalse(DashboardPermissions.canUseModerationAction(permissions, staff, DashboardPermissions.MOD_KICK));
        assertFalse(DashboardPermissions.canUseModerationAction(permissions, staff, DashboardPermissions.ADMIN_SETTINGS));

        assertTrue(DashboardPermissions.STAFF_MODERATION_NODES.containsAll(List.of(
                DashboardPermissions.VANISH,
                DashboardPermissions.INVSEE,
                DashboardPermissions.ENDERSEE,
                DashboardPermissions.MOD_FREEZE,
                DashboardPermissions.MOD_KICK,
                DashboardPermissions.MOD_MUTE,
                DashboardPermissions.MOD_WARN,
                DashboardPermissions.MOD_HISTORY,
                DashboardPermissions.MOD_BAN
        )));
        assertEquals(9, DashboardPermissions.STAFF_MODERATION_NODES.size());
    }

    @Test
    void playerDashboardContainsOnlyPlayerActions(@TempDir Path tempDir) {
        DashboardNavigationFacade facade = facade(tempDir, Map.of());
        List<PlayerActionEntry> entries = PlayerDashboardMenu.buildSearchEntries(facade);

        assertFalse(entries.isEmpty());
        assertTrue(entries.stream().anyMatch(entry -> entry.label().equals("Homes")));
        assertTrue(entries.stream().anyMatch(entry -> entry.label().equals("Ritual List")));
        assertTrue(entries.stream().anyMatch(entry -> entry.label().equals("Custom Items Catalog")));
        assertTrue(entries.stream().anyMatch(entry -> entry.label().equals("AFK Toggle")));

        for (PlayerActionEntry entry : entries) {
            String text = (entry.categoryId() + " " + entry.label() + " " + entry.description())
                    .toLowerCase(Locale.ROOT);
            assertFalse(text.contains("admin"), "Player action leaked admin text: " + entry.label());
            assertFalse(text.contains("moderate"), "Player action leaked moderation text: " + entry.label());
            assertFalse(text.contains("ban"), "Player action leaked ban text: " + entry.label());
            assertFalse(text.contains("vanish"), "Player action leaked vanish text: " + entry.label());
            assertFalse(text.contains("reload"), "Player action leaked reload text: " + entry.label());
            assertTrue(List.of("teleportation", "kits", "stats", "custom", "gameplay")
                    .contains(entry.categoryId()), "Unexpected player category: " + entry.categoryId());
        }
    }

    @Test
    void guiSettingsParseOverridesAndFallbackOnBadValues(@TempDir Path tempDir) throws Exception {
        Path guiPath = tempDir.resolve("modules/gui.yml");
        Files.createDirectories(guiPath.getParent());
        Files.writeString(guiPath, """
                menus:
                  player:
                    title: "<#1B1F24>Custom Player"
                    slots:
                      teleportation: 20
                      kits: 99
                      stats: -1
                    icons:
                      teleportation: DIAMOND
                      kits: NOT_A_REAL_MATERIAL
                      stats: AIR
                """, StandardCharsets.UTF_8);

        GuiSettings settings = GuiSettings.load(guiPath);

        assertEquals("<#1B1F24>Custom Player", settings.title("menus.player.title", "fallback"));
        assertEquals(Material.DIAMOND,
                settings.icon("menus.player.icons.teleportation", Material.COMPASS));
        assertEquals(Material.CHEST,
                settings.icon("menus.player.icons.kits", Material.CHEST));
        assertEquals(Material.DIAMOND_SWORD,
                settings.icon("menus.player.icons.stats", Material.DIAMOND_SWORD));
        assertEquals(20, settings.slot("menus.player.slots.teleportation", 10));
        assertEquals(12, settings.slot("menus.player.slots.kits", 12));
        assertEquals(14, settings.slot("menus.player.slots.stats", 14));

        // Untouched keys come from bundled modules/gui.yml defaults.
        assertEquals(16, settings.slot("menus.player.slots.custom", 99));
        assertEquals("<#1B1F24>Admin <#5CE65C>Dashboard",
                settings.title("menus.admin.title", "fallback"));
        assertEquals(List.of(11, 13, 15, 17, 21),
                settings.slots("menus.player-category.action-slots", List.of(1, 2)));
    }

    @Test
    void guiSettingsUseSafeDefaultsForMissingOrMalformedInput(@TempDir Path tempDir) throws Exception {
        GuiSettings empty = GuiSettings.fromYamlString("");
        assertEquals("Fallback Title", empty.title("menus.player.title", "Fallback Title"));
        assertEquals(Material.COMPASS, empty.icon("menus.player.icons.missing", Material.COMPASS));
        assertEquals(10, empty.slot("menus.player.slots.teleportation", 10));
        assertEquals(List.of(11, 13),
                empty.slots("menus.player-category.action-slots", List.of(11, 13)));

        GuiSettings filtered = GuiSettings.fromYamlString("""
                menus:
                  sample:
                    action-slots: [99, -2, 4, 4, 7]
                """);
        assertEquals(List.of(4, 7), filtered.slots("menus.sample.action-slots", List.of(1)));
        assertEquals(List.of(1), filtered.slots("menus.sample.missing", List.of(1)));

        Path malformed = tempDir.resolve("malformed-gui.yml");
        Files.writeString(malformed, "menus: [broken", StandardCharsets.UTF_8);
        GuiSettings afterMalformed = GuiSettings.load(malformed);
        assertEquals("Safe", afterMalformed.title("menus.unknown.title", "Safe"));
        assertEquals(Material.BOOK, afterMalformed.icon("menus.unknown.icon", Material.BOOK));
        assertEquals(5, afterMalformed.slot("menus.unknown.slot", 5));
        assertEquals("<#1B1F24>Player <#5CE65C>Dashboard",
                afterMalformed.title("menus.player.title", "fallback"));
    }
}
