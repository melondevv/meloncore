package dev.melondev.meloncore.core.permission;

import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Central granular permission service supporting per-feature, per-action, per-world checks,
 * optional LuckPerms metadata/prefix hook, and strict explicit non-OP bypass checks.
 */
public class PermissionService {

    private static final String WILDCARD_PROBE = "meloncore.__wildcard_probe_never_granted__";

    private volatile Function<UUID, String> prefixProvider;
    private volatile Function<UUID, String> primaryGroupProvider;

    public void registerExternalMetaProviders(
            Function<UUID, String> prefixProvider,
            Function<UUID, String> primaryGroupProvider
    ) {
        this.prefixProvider = prefixProvider;
        this.primaryGroupProvider = primaryGroupProvider;
    }

    public void clearExternalMetaProviders() {
        this.prefixProvider = null;
        this.primaryGroupProvider = null;
    }

    public boolean has(CommandSender sender, String node) {
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(node, "node");
        if (sender instanceof ConsoleCommandSender) {
            return true;
        }
        return sender.hasPermission(node);
    }

    public boolean hasInWorld(Player player, String baseNode, World world) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(baseNode, "baseNode");
        if (world != null) {
            String worldNode = baseNode + ".world." + world.getName().toLowerCase();
            if (player.isPermissionSet(worldNode)) {
                return player.hasPermission(worldNode);
            }
        }
        return player.hasPermission(baseNode);
    }

    /**
     * Strict bypass check: when {@code allowOpBypass} is {@code false}, neither OP status nor
     * a blanket wildcard ({@code *}) satisfies the check — the exact permission node MUST be
     * explicitly assigned and true.
     */
    public boolean hasExplicitBypass(Permissible target, String bypassNode, boolean allowOpBypass) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(bypassNode, "bypassNode");
        if (target instanceof ConsoleCommandSender) {
            return true;
        }
        if (allowOpBypass && target.hasPermission(bypassNode)) {
            return true;
        }
        // Reject implicit OP or '*' wildcard grants unless the specific node is explicitly set
        if (!target.isPermissionSet(bypassNode)) {
            return false;
        }
        if (target.hasPermission(WILDCARD_PROBE) && !isDirectlyAttachedTrue(target, bypassNode)) {
            return false;
        }
        return target.hasPermission(bypassNode);
    }

    private boolean isDirectlyAttachedTrue(Permissible target, String node) {
        return target.getEffectivePermissions().stream()
                .anyMatch(info -> info.getPermission().equalsIgnoreCase(node) && info.getValue());
    }

    public Optional<String> prefix(UUID playerId) {
        Function<UUID, String> fn = prefixProvider;
        if (fn == null || playerId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(fn.apply(playerId)).filter(s -> !s.isBlank());
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    public Optional<String> primaryGroup(UUID playerId) {
        Function<UUID, String> fn = primaryGroupProvider;
        if (fn == null || playerId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(fn.apply(playerId)).filter(s -> !s.isBlank());
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
