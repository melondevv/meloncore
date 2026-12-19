package dev.melondev.meloncore.integrations.luckperms;

import dev.melondev.meloncore.core.permission.PermissionService;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.model.user.User;

import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Optional LuckPerms bridge. Loaded only after MelonCore confirms LuckPerms is
 * installed and enabled. Registers cached prefix and primary-group metadata
 * providers into {@link PermissionService} and clears them on shutdown.
 */
public final class LuckPermsBridge {

    private final PermissionService permissions;
    private final Logger logger;
    private volatile LuckPerms luckPerms;
    private volatile boolean registered;

    public LuckPermsBridge(PermissionService permissions, Logger logger) {
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public boolean enable() {
        try {
            LuckPerms api = LuckPermsProvider.get();
            if (api == null) {
                return false;
            }
            this.luckPerms = api;
            permissions.registerExternalMetaProviders(this::prefixFor, this::primaryGroupFor);
            this.registered = true;
            return true;
        } catch (Throwable t) {
            logger.info("[MelonCore/Integrations] LuckPerms API unavailable ("
                    + t.getClass().getSimpleName() + "); bridge not activated.");
            disable();
            return false;
        }
    }

    public void disable() {
        boolean wasRegistered = registered;
        registered = false;
        luckPerms = null;
        if (wasRegistered) {
            permissions.clearExternalMetaProviders();
        }
    }

    public boolean isRegistered() {
        return registered;
    }

    private String prefixFor(UUID playerId) {
        CachedMetaData meta = metaFor(playerId);
        return meta == null ? null : meta.getPrefix();
    }

    private String primaryGroupFor(UUID playerId) {
        CachedMetaData meta = metaFor(playerId);
        return meta == null ? null : meta.getPrimaryGroup();
    }

    private CachedMetaData metaFor(UUID playerId) {
        LuckPerms api = luckPerms;
        if (api == null || playerId == null) {
            return null;
        }
        try {
            User user = api.getUserManager().getUser(playerId);
            if (user == null) {
                return null;
            }
            return user.getCachedData().getMetaData();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
