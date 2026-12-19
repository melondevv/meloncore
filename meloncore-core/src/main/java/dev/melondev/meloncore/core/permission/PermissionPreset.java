package dev.melondev.meloncore.core.permission;

import java.util.Set;

/**
 * Built-in recommended permission presets for server administrators.
 */
public enum PermissionPreset {

    PLAYER("player", Set.of(
            "meloncore.use",
            "meloncore.menu.player",
            "meloncore.home.use",
            "meloncore.home.set",
            "meloncore.home.delete",
            "meloncore.tpa.use",
            "meloncore.rtp.use",
            "meloncore.spawn",
            "meloncore.warp.use",
            "meloncore.back",
            "meloncore.kit.use",
            "meloncore.stats.view",
            "meloncore.leaderboard.view",
            "meloncore.achievements.view",
            "meloncore.ritual.use",
            "meloncore.afk.use"
    )),

    STAFF("staff", Set.of(
            "meloncore.staff.gui",
            "meloncore.staff.chat",
            "meloncore.vanish.use",
            "meloncore.vanish.see",
            "meloncore.invsee.view",
            "meloncore.endersee.view",
            "meloncore.mod.warn",
            "meloncore.mod.mute",
            "meloncore.mod.kick",
            "meloncore.mod.freeze",
            "meloncore.mod.history",
            "meloncore.defensive.alerts",
            "meloncore.audit.view"
    )),

    ADMIN("admin", Set.of(
            "meloncore.admin.gui",
            "meloncore.admin.settings",
            "meloncore.reload",
            "meloncore.setup",
            "meloncore.backup",
            "meloncore.world.admin",
            "meloncore.smp.start",
            "meloncore.kit.admin",
            "meloncore.combat.admin",
            "meloncore.custom.admin",
            "meloncore.restrictions.admin",
            "meloncore.mod.ban",
            "meloncore.mod.unban",
            "meloncore.mod.maintenance",
            "meloncore.invsee.edit",
            "meloncore.endersee.edit",
            "meloncore.defensive.admin"
    ));

    private final String id;
    private final Set<String> nodes;

    PermissionPreset(String id, Set<String> nodes) {
        this.id = id;
        this.nodes = nodes;
    }

    public String id() { return id; }
    public Set<String> nodes() { return nodes; }
}
