package dev.melondev.meloncore.plugin.menu;

import dev.melondev.meloncore.core.permission.PermissionService;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Objects;

/**
 * Central permission node catalog and live permission helpers for MelonCore dashboards.
 * Keeping nodes in one place guarantees player, staff, and admin surfaces stay strictly separated.
 */
public final class DashboardPermissions {

    private DashboardPermissions() {
    }

    public static final String PLAYER_DASHBOARD = "meloncore.menu.player";
    public static final String STAFF_DASHBOARD = "meloncore.staff.gui";
    public static final String ADMIN_DASHBOARD = "meloncore.admin.gui";
    public static final String ADMIN_SETTINGS = "meloncore.admin.settings";

    public static final String VANISH = "meloncore.vanish.use";
    public static final String INVSEE = "meloncore.invsee.view";
    public static final String ENDERSEE = "meloncore.endersee.view";
    public static final String MOD_FREEZE = "meloncore.mod.freeze";
    public static final String MOD_KICK = "meloncore.mod.kick";
    public static final String MOD_MUTE = "meloncore.mod.mute";
    public static final String MOD_WARN = "meloncore.mod.warn";
    public static final String MOD_HISTORY = "meloncore.mod.history";
    public static final String MOD_BAN = "meloncore.mod.ban";

    public static final String STAFF_CHAT = "meloncore.staff.chat";
    public static final String AUDIT_VIEW = "meloncore.audit.view";
    public static final String DEFENSIVE_ADMIN = "meloncore.defensive.admin";
    public static final String DEFENSIVE_ALERTS = "meloncore.defensive.alerts";

    public static final String WORLD_ADMIN = "meloncore.world.admin";
    public static final String RELOAD = "meloncore.reload";
    public static final String BACKUP = "meloncore.backup";
    public static final String SETUP = "meloncore.setup";

    /** Granular nodes revalidated on every moderation-menu click. */
    public static final List<String> STAFF_MODERATION_NODES = List.of(
            VANISH, INVSEE, ENDERSEE, MOD_FREEZE, MOD_KICK, MOD_MUTE, MOD_WARN, MOD_HISTORY, MOD_BAN
    );

    /** Permissions that belong exclusively to staff/admin surfaces. */
    public static final List<String> PRIVILEGED_NODES = List.of(
            STAFF_DASHBOARD, ADMIN_DASHBOARD, ADMIN_SETTINGS,
            VANISH, INVSEE, ENDERSEE, MOD_FREEZE, MOD_KICK, MOD_MUTE, MOD_WARN, MOD_HISTORY, MOD_BAN,
            STAFF_CHAT, AUDIT_VIEW, DEFENSIVE_ADMIN, DEFENSIVE_ALERTS,
            WORLD_ADMIN, RELOAD, BACKUP, SETUP
    );

    public static boolean has(PermissionService permissions, Player player, String node) {
        Objects.requireNonNull(permissions, "permissions");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(node, "node");
        return permissions.has(player, node);
    }

    public static boolean canOpenPlayerDashboard(PermissionService permissions, Player player) {
        return has(permissions, player, PLAYER_DASHBOARD);
    }

    public static boolean canOpenStaffDashboard(PermissionService permissions, Player player) {
        return has(permissions, player, STAFF_DASHBOARD);
    }

    public static boolean canOpenAdminDashboard(PermissionService permissions, Player player) {
        return has(permissions, player, ADMIN_DASHBOARD);
    }

    public static boolean canEditAdminSettings(PermissionService permissions, Player player) {
        return has(permissions, player, ADMIN_SETTINGS);
    }

    public static boolean canUseModerationAction(PermissionService permissions, Player player, String node) {
        if (!STAFF_MODERATION_NODES.contains(node)) {
            return false;
        }
        return has(permissions, player, node);
    }
}
