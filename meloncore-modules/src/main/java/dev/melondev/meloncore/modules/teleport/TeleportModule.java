package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.WarpRecord;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.TeleportService;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Teleport module supplying homes, TPA requests, random teleportation, spawn, warps,
 * {@code /back}, shared warmup/safety enforcement, and the teleport GUI suite.
 */
public final class TeleportModule implements MelonModule {

    public static final String ID = "teleport";

    public static final String PERM_HOME_USE = "meloncore.home.use";
    public static final String PERM_HOME_SET = "meloncore.home.set";
    public static final String PERM_HOME_DELETE = "meloncore.home.delete";
    public static final String PERM_HOME_UNLIMITED = "meloncore.home.unlimited";
    public static final String PERM_TPA_USE = "meloncore.tpa.use";
    public static final String PERM_RTP_USE = "meloncore.rtp.use";
    public static final String PERM_SPAWN = "meloncore.spawn";
    public static final String PERM_SPAWN_ADMIN = "meloncore.spawn.admin";
    public static final String PERM_WARP_USE = "meloncore.warp.use";
    public static final String PERM_WARP_ADMIN = "meloncore.warp.admin";
    public static final String PERM_BACK = "meloncore.back";

    private static final String RTP_COOLDOWN_BUCKET = "teleport:rtp";

    private ModuleContext ctx;
    private TeleportConfig config = TeleportConfig.defaults();
    private TeleportManager manager;
    private TpaRequestRegistry tpaRequests = new TpaRequestRegistry();
    private TeleportCommands commandRegistrar;
    private boolean enabled;
    private boolean serviceRegistered;

    private final Map<UUID, PendingWarmup> warmups = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> rtpInProgress = ConcurrentHashMap.newKeySet();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "Teleport";
    }

    @Override
    public String description() {
        return "Homes, TPA requests, random teleport, spawn, warps, and /back";
    }

    @Override
    public void onLoad(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        this.config = TeleportConfig.from(ctx.config());
    }

    @Override
    public void onEnable(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        this.config = TeleportConfig.from(ctx.config());

        this.tpaRequests = new TpaRequestRegistry();
        this.tpaRequests.setExpirySeconds(config.tpaExpirySeconds());

        this.manager = new TeleportManager(
                ctx.playerData(),
                ctx.storage(),
                ctx.dataDir(),
                ctx.scheduler(),
                TeleportEventDispatcher.bukkit(),
                config
        );

        if (this.commandRegistrar == null) {
            this.commandRegistrar = new TeleportCommands(this);
        }
        this.commandRegistrar.register(ctx);
        ctx.registerListener(new TeleportListener(this));
        ctx.services().register(TeleportService.class, manager);
        this.serviceRegistered = true;
        this.enabled = true;
    }

    @Override
    public void onDisable() {
        this.enabled = false;
        for (PendingWarmup pending : new ArrayList<>(warmups.values())) {
            ScheduledHandle handle = pending.handle;
            if (handle != null) {
                handle.cancel();
            }
        }
        warmups.clear();
        rtpInProgress.clear();
        tpaRequests.clear();
        if (manager != null) {
            manager.clearAllBack();
        }
        if (ctx != null) {
            if (commandRegistrar != null) {
                commandRegistrar.unregisterSubcommands(ctx);
            }
            if (serviceRegistered) {
                ctx.services().unregister(TeleportService.class);
                serviceRegistered = false;
            }
            ctx.cleanupOwnedResources();
            ctx.storage().flushAll(5, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return TeleportConfig.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        this.config = TeleportConfig.from(validated);
        if (manager != null) {
            manager.setConfig(this.config);
        }
        if (tpaRequests != null) {
            tpaRequests.setExpirySeconds(this.config.tpaExpirySeconds());
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public ModuleContext ctx() {
        return ctx;
    }

    public TeleportConfig config() {
        return config;
    }

    public TeleportManager manager() {
        return manager;
    }

    public TpaRequestRegistry tpaRequests() {
        return tpaRequests;
    }

    public MessageService messages() {
        return ctx.messages();
    }

    public GuiEngine gui() {
        return ctx.gui();
    }

    // ---------------------------------------------------------------------
    // GUI entry points
    // ---------------------------------------------------------------------

    public void openHub(Player player) {
        if (ctx == null || player == null) {
            return;
        }
        ctx.gui().open(player, new TeleportHubMenu(this, ctx.messages()));
    }

    public void openHomes(Player player) {
        if (ctx == null || player == null) {
            return;
        }
        ctx.gui().open(player, new HomesMenu(this, ctx.messages(), ctx.gui()));
    }

    public void openWarps(Player player) {
        if (ctx == null || player == null) {
            return;
        }
        ctx.gui().open(player, new WarpsMenu(this, ctx.messages(), ctx.gui()));
    }

    // ---------------------------------------------------------------------
    // Messaging and permission helpers
    // ---------------------------------------------------------------------

    public void sendMessage(CommandSender target, String miniMessage) {
        sendMessage(target, miniMessage, Map.of());
    }

    public void sendMessage(CommandSender target, String miniMessage, Map<String, String> placeholders) {
        if (target == null || ctx == null) {
            return;
        }
        ctx.messages().sendRaw(target, miniMessage, placeholders);
    }

    public void sendNoPermission(CommandSender target, String node) {
        if (target == null || ctx == null) {
            return;
        }
        ctx.messages().send(target, "command.no-permission", Map.of("permission", node == null ? "" : node));
    }

    public boolean hasPermission(Player player, String node) {
        return ctx != null && player != null && ctx.permissions().has(player, node);
    }

    // ---------------------------------------------------------------------
    // Homes
    // ---------------------------------------------------------------------

    public boolean setHomeFromCommand(Player player, String rawName) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            sendMessage(player, "<prefix><#FB7185>Invalid home name. Use 1-24 letters, numbers, '_' or '-'.");
            return false;
        }
        String name = parsed.get();
        boolean unlimited = ctx.permissions().hasExplicitBypass(player, PERM_HOME_UNLIMITED, false);
        PlayerHomeStore.SetResult result = manager.trySetHome(
                player.getUniqueId(), name, player.getLocation(), unlimited);
        switch (result) {
            case SUCCESS -> {
                sendMessage(player, "<prefix><#5CE65C>Home '<#E5E7EB><name><#5CE65C>' set.", Map.of("name", name));
                return true;
            }
            case INVALID_NAME -> sendMessage(player,
                    "<prefix><#FB7185>Invalid home name. Use 1-24 letters, numbers, '_' or '-'.");
            case INVALID_LOCATION -> sendMessage(player,
                    "<prefix><#FB7185>Could not read your current location.");
            case BLOCKED_WORLD -> sendMessage(player,
                    "<prefix><#FB7185>You cannot set homes in this world.");
            case LIMIT_REACHED -> sendMessage(player,
                    "<prefix><#FB7185>You reached your home limit (<#5CE65C><limit><#FB7185>). Delete one with /delhome first.",
                    Map.of("limit", String.valueOf(config.maxHomes())));
        }
        return false;
    }

    public boolean deleteHomeFromCommand(Player player, String rawName) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            sendMessage(player, "<prefix><#FB7185>Invalid home name. Use 1-24 letters, numbers, '_' or '-'.");
            return false;
        }
        String name = parsed.get();
        if (!manager.deleteHome(player.getUniqueId(), name)) {
            sendMessage(player, "<prefix><#FB7185>Home '<#E5E7EB><name><#FB7185>' was not found.", Map.of("name", name));
            return false;
        }
        sendMessage(player, "<prefix><#5CE65C>Home '<#E5E7EB><name><#5CE65C>' deleted.", Map.of("name", name));
        return true;
    }

    public void teleportToHome(Player player, HomeRecord home) {
        World world = resolveWorld(home.worldName());
        if (world == null) {
            sendMessage(player, "<prefix><#FB7185>World '<#E5E7EB><world><#FB7185>' is not loaded.",
                    Map.of("world", home.worldName()));
            return;
        }
        Location target = new Location(world, home.x(), home.y(), home.z(), home.yaw(), home.pitch());
        requestTeleport(player, target, "home");
    }

    // ---------------------------------------------------------------------
    // TPA
    // ---------------------------------------------------------------------

    public void sendTpaRequest(Player sender, Player target, TpaRequestRegistry.RequestType type) {
        if (sender == null || target == null) {
            return;
        }
        if (sender.getUniqueId().equals(target.getUniqueId())) {
            sendMessage(sender, "<prefix><#FB7185>You cannot send a teleport request to yourself.");
            return;
        }
        if (isCombatBlocked(sender)) {
            sendMessage(sender, "<prefix><#FB7185>You cannot request a teleport while in combat.");
            return;
        }
        TpaRequestRegistry.CreateResult result = tpaRequests.create(
                sender.getUniqueId(), target.getUniqueId(), type);
        switch (result) {
            case SELF -> sendMessage(sender,
                    "<prefix><#FB7185>You cannot send a teleport request to yourself.");
            case TARGET_DISABLED -> sendMessage(sender,
                    "<prefix><#FB7185><player> has teleport requests disabled.", Map.of("player", target.getName()));
            case ALREADY_PENDING -> sendMessage(sender,
                    "<prefix><#FB7185>You already have a pending teleport request to <player>.",
                    Map.of("player", target.getName()));
            case CREATED -> {
                sendMessage(sender, "<prefix><#9CA3AF>Teleport request sent to <#5CE65C><player><#9CA3AF>.",
                        Map.of("player", target.getName()));
                if (type == TpaRequestRegistry.RequestType.TO_TARGET) {
                    sendMessage(target,
                            "<prefix><#5CE65C><player> <#E5E7EB>wants to teleport to you. <#5CE65C>/tpaccept <#9CA3AF>or <#FB7185>/tpdeny",
                            Map.of("player", sender.getName()));
                } else {
                    sendMessage(target,
                            "<prefix><#5CE65C><player> <#E5E7EB>wants you to teleport to them. <#5CE65C>/tpaccept <#9CA3AF>or <#FB7185>/tpdeny",
                            Map.of("player", sender.getName()));
                }
            }
        }
    }

    public void acceptTpaRequest(Player acceptor, String senderNameArg) {
        if (acceptor == null) {
            return;
        }
        if (tpaRequests.isTpaDisabled(acceptor.getUniqueId())) {
            sendMessage(acceptor, "<prefix><#FB7185>TPA requests are disabled. Use /tpatoggle to enable them.");
            return;
        }
        TpaRequestRegistry.TeleportRequest request;
        if (senderNameArg == null || senderNameArg.isBlank()) {
            Optional<TpaRequestRegistry.TeleportRequest> latest = tpaRequests.latestIncoming(acceptor.getUniqueId());
            if (latest.isEmpty()) {
                sendMessage(acceptor, "<prefix><#9CA3AF>You have no pending teleport requests.");
                return;
            }
            request = latest.get();
        } else {
            Player sender = onlinePlayerByName(senderNameArg);
            if (sender == null) {
                sendMessage(acceptor, "<prefix><#FB7185>Player '<#E5E7EB><player><#FB7185>' is not online.",
                        Map.of("player", senderNameArg));
                return;
            }
            Optional<TpaRequestRegistry.TeleportRequest> found = tpaRequests.findIncoming(
                    acceptor.getUniqueId(), sender.getUniqueId());
            if (found.isEmpty()) {
                sendMessage(acceptor, "<prefix><#FB7185>No pending teleport request from <#E5E7EB><player><#FB7185>.",
                        Map.of("player", senderNameArg));
                return;
            }
            request = found.get();
        }

        Optional<TpaRequestRegistry.TeleportRequest> removed = tpaRequests.removeIncoming(
                request.target(), request.sender());
        if (removed.isEmpty()) {
            sendMessage(acceptor, "<prefix><#FB7185>That teleport request is no longer available.");
            return;
        }
        TpaRequestRegistry.TeleportRequest accepted = removed.get();
        Player sender = onlinePlayer(accepted.sender());
        if (sender == null || !sender.isOnline()) {
            sendMessage(acceptor, "<prefix><#FB7185>That player is no longer online.");
            return;
        }

        if (accepted.type() == TpaRequestRegistry.RequestType.TO_TARGET) {
            Location targetLocation = acceptor.getLocation();
            sendMessage(sender, "<prefix><#5CE65C>Your teleport request was accepted.");
            sendMessage(acceptor, "<prefix><#9CA3AF>Accepted teleport request from <#E5E7EB><player><#9CA3AF>.",
                    Map.of("player", sender.getName()));
            ctx.scheduler().runEntity(sender, () -> {
                if (sender.isOnline()) {
                    requestTeleport(sender, targetLocation, "tpa");
                }
            });
        } else {
            sendMessage(sender, "<prefix><#5CE65C><player> <#E5E7EB>accepted your request to teleport to them.",
                    Map.of("player", acceptor.getName()));
            sendMessage(acceptor, "<prefix><#9CA3AF>Teleporting to <#E5E7EB><player><#9CA3AF>.",
                    Map.of("player", sender.getName()));
            ctx.scheduler().runEntity(sender, () -> {
                if (!sender.isOnline()) {
                    return;
                }
                Location senderLocation = sender.getLocation();
                ctx.scheduler().runEntity(acceptor, () -> {
                    if (acceptor.isOnline()) {
                        requestTeleport(acceptor, senderLocation, "tpahere");
                    }
                });
            });
        }
    }

    public void denyTpaRequest(Player target, String senderNameArg) {
        if (target == null) {
            return;
        }
        TpaRequestRegistry.TeleportRequest request;
        if (senderNameArg == null || senderNameArg.isBlank()) {
            Optional<TpaRequestRegistry.TeleportRequest> latest = tpaRequests.latestIncoming(target.getUniqueId());
            if (latest.isEmpty()) {
                sendMessage(target, "<prefix><#9CA3AF>You have no pending teleport requests.");
                return;
            }
            request = latest.get();
        } else {
            Player sender = onlinePlayerByName(senderNameArg);
            if (sender == null) {
                sendMessage(target, "<prefix><#FB7185>Player '<#E5E7EB><player><#FB7185>' is not online.",
                        Map.of("player", senderNameArg));
                return;
            }
            Optional<TpaRequestRegistry.TeleportRequest> found = tpaRequests.findIncoming(
                    target.getUniqueId(), sender.getUniqueId());
            if (found.isEmpty()) {
                sendMessage(target, "<prefix><#FB7185>No pending teleport request from <#E5E7EB><player><#FB7185>.",
                        Map.of("player", senderNameArg));
                return;
            }
            request = found.get();
        }
        Optional<TpaRequestRegistry.TeleportRequest> removed = tpaRequests.removeIncoming(
                request.target(), request.sender());
        if (removed.isEmpty()) {
            sendMessage(target, "<prefix><#FB7185>That teleport request is no longer available.");
            return;
        }
        String senderName = senderNameArg != null && !senderNameArg.isBlank() ? senderNameArg : null;
        Player sender = onlinePlayer(request.sender());
        if (senderName == null) {
            senderName = sender != null ? sender.getName() : "Player";
        }
        sendMessage(target, "<prefix><#9CA3AF>Denied teleport request from <#E5E7EB><player><#9CA3AF>.",
                Map.of("player", senderName));
        if (sender != null && sender.isOnline()) {
            sendMessage(sender, "<prefix><#FB7185><player> denied your teleport request.",
                    Map.of("player", target.getName()));
        }
    }

    /**
     * @return {@code true} when TPA requests are now disabled, {@code false} when enabled
     */
    public boolean toggleTpa(Player player) {
        boolean disabled = tpaRequests.toggleTpa(player.getUniqueId());
        if (disabled) {
            tpaRequests.clearIncoming(player.getUniqueId());
            sendMessage(player, "<prefix><#FB7185>TPA requests disabled.");
        } else {
            sendMessage(player, "<prefix><#5CE65C>TPA requests enabled.");
        }
        return disabled;
    }

    public boolean isTpaDisabled(Player player) {
        return tpaRequests.isTpaDisabled(player.getUniqueId());
    }

    // ---------------------------------------------------------------------
    // Spawn, warps, and /back
    // ---------------------------------------------------------------------

    public void teleportToSpawn(Player player) {
        Optional<Location> spawn = manager.spawnLocation();
        if (spawn.isEmpty()) {
            sendMessage(player, "<prefix><#FB7185>Spawn is not set yet.");
            return;
        }
        requestTeleport(player, spawn.get(), "spawn");
    }

    public boolean setSpawnAtPlayer(Player player) {
        Location location = player.getLocation().clone();
        if (!manager.setSpawn(location)) {
            sendMessage(player, "<prefix><#FB7185>Could not save spawn location.");
            return false;
        }
        sendMessage(player, "<prefix><#5CE65C>Spawn location updated.");
        if (ctx.auditLog() != null && location.getWorld() != null) {
            ctx.auditLog().record(player.getUniqueId(), player.getName(), ID, "setspawn",
                    location.getWorld().getName(), formatCoordinates(location));
        }
        return true;
    }

    public boolean setWarpAtPlayer(Player player, String rawName, String permissionArg) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            sendMessage(player, "<prefix><#FB7185>Invalid warp name. Use 1-24 letters, numbers, '_' or '-'.");
            return false;
        }
        String permission = permissionArg == null ? "" : permissionArg.trim();
        if (!TeleportNames.isValidPermission(permission)) {
            sendMessage(player, "<prefix><#FB7185>Invalid permission node. Allowed: letters, numbers, '_', '.', '-' and '*'.");
            return false;
        }
        String name = parsed.get();
        Location location = player.getLocation();
        if (!manager.setWarp(name, location, permission, "ENDER_PEARL")) {
            sendMessage(player, "<prefix><#FB7185>Could not save warp '<#E5E7EB><name><#FB7185>'.",
                    Map.of("name", name));
            return false;
        }
        String permissionNote = permission.isEmpty() ? "none" : permission;
        sendMessage(player, "<prefix><#5CE65C>Warp '<#E5E7EB><name><#5CE65C>' set. <#9CA3AF>Permission: <#E5E7EB><permission>",
                Map.of("name", name, "permission", permissionNote));
        if (ctx.auditLog() != null && location.getWorld() != null) {
            ctx.auditLog().record(player.getUniqueId(), player.getName(), ID, "setwarp", name,
                    location.getWorld().getName() + " @ " + formatCoordinates(location)
                            + " perm=" + permissionNote);
        }
        return true;
    }

    public boolean deleteWarpFromCommand(Player player, String rawName) {
        Optional<String> parsed = TeleportNames.parseName(rawName);
        if (parsed.isEmpty()) {
            sendMessage(player, "<prefix><#FB7185>Invalid warp name. Use 1-24 letters, numbers, '_' or '-'.");
            return false;
        }
        String name = parsed.get();
        Optional<WarpRecord> existing = manager.warp(name);
        if (!manager.deleteWarp(name)) {
            sendMessage(player, "<prefix><#FB7185>Warp '<#E5E7EB><name><#FB7185>' does not exist.",
                    Map.of("name", name));
            return false;
        }
        sendMessage(player, "<prefix><#5CE65C>Warp '<#E5E7EB><name><#5CE65C>' deleted.", Map.of("name", name));
        if (ctx.auditLog() != null) {
            String details = existing
                    .map(w -> w.worldName() + " @ " + formatCoords(w.x(), w.y(), w.z()))
                    .orElse("removed");
            ctx.auditLog().record(player.getUniqueId(), player.getName(), ID, "delwarp", name, details);
        }
        return true;
    }

    public boolean canUseWarp(Player player, WarpRecord warp) {
        String permission = warp.permission();
        if (permission == null || permission.isBlank()) {
            return true;
        }
        return hasPermission(player, permission);
    }

    public void teleportToWarp(Player player, WarpRecord warp) {
        if (!canUseWarp(player, warp)) {
            sendNoPermission(player, warp.permission());
            return;
        }
        World world = resolveWorld(warp.worldName());
        if (world == null) {
            sendMessage(player, "<prefix><#FB7185>World '<#E5E7EB><world><#FB7185>' is not loaded.",
                    Map.of("world", warp.worldName()));
            return;
        }
        Location target = new Location(world, warp.x(), warp.y(), warp.z(), warp.yaw(), warp.pitch());
        requestTeleport(player, target, "warp");
    }

    public void teleportBack(Player player) {
        Optional<Location> target = manager.lastLocation(player.getUniqueId());
        if (target.isEmpty() || target.get().getWorld() == null) {
            sendMessage(player, "<prefix><#FB7185>You have no previous location to return to.");
            return;
        }
        requestTeleport(player, target.get(), "back", true);
    }

    // ---------------------------------------------------------------------
    // Shared teleport pipeline (combat check, warmup, event, async teleport)
    // ---------------------------------------------------------------------

    public boolean requestTeleport(Player player, Location destination, String cause) {
        return requestTeleport(player, destination, cause, false);
    }

    public boolean requestTeleport(Player player, Location destination, String cause, boolean consumeBackOnSuccess) {
        if (!enabled) {
            sendMessage(player, "<prefix><#FB7185>The teleport module is currently disabled.");
            return false;
        }
        if (destination == null || destination.getWorld() == null) {
            sendMessage(player, "<prefix><#FB7185>That destination is unavailable.");
            return false;
        }
        if (isCombatBlocked(player)) {
            sendMessage(player, "<prefix><#FB7185>You cannot teleport while in combat.");
            return false;
        }
        cancelWarmup(player.getUniqueId(), false, null);

        int warmupSeconds = config.warmupSeconds();
        if (warmupSeconds <= 0) {
            executeTeleport(player, destination.clone(), cause, consumeBackOnSuccess);
            return true;
        }

        PendingWarmup pending = new PendingWarmup(player, destination.clone(), cause, consumeBackOnSuccess);
        warmups.put(player.getUniqueId(), pending);
        sendMessage(player, "<prefix><#FBBF24>Teleporting in <#5CE65C><seconds>s<#FBBF24>. Do not move or take damage.",
                Map.of("seconds", String.valueOf(warmupSeconds)));
        ScheduledHandle handle = ctx.scheduler().runEntityDelayed(
                player,
                () -> completeWarmup(pending),
                () -> warmups.remove(player.getUniqueId(), pending),
                warmupSeconds * 20L
        );
        pending.handle = handle;
        return true;
    }

    public boolean isCombatBlocked(Player player) {
        if (!config.blockInCombat() || ctx == null) {
            return false;
        }
        Optional<CombatService> combat = ctx.services().find(CombatService.class);
        return combat.map(service -> service.isInCombat(player.getUniqueId())).orElse(false);
    }

    private void completeWarmup(PendingWarmup pending) {
        if (!warmups.remove(pending.playerId, pending)) {
            return;
        }
        Player player = pending.player;
        if (!player.isOnline()) {
            return;
        }
        if (isCombatBlocked(player)) {
            sendMessage(player, "<prefix><#FB7185>Teleport cancelled: you are in combat.");
            return;
        }
        executeTeleport(player, pending.destination, pending.cause, pending.consumeBackOnSuccess);
    }

    private void executeTeleport(Player player, Location destination, String cause, boolean consumeBackOnSuccess) {
        CompletableFuture<Boolean> future;
        if (consumeBackOnSuccess) {
            future = manager.teleportRaw(player, destination, cause).thenApply(ok -> {
                if (Boolean.TRUE.equals(ok)) {
                    manager.consumeBackIfMatches(player.getUniqueId(), destination);
                }
                return ok;
            });
        } else {
            future = manager.teleportSafe(player, destination, cause);
        }
        future.whenComplete((ok, error) -> {
            boolean success = error == null && Boolean.TRUE.equals(ok);
            if (ctx == null) {
                return;
            }
            ctx.scheduler().runEntity(player, () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (success) {
                    sendMessage(player, "<prefix><#5CE65C>Teleported.");
                } else {
                    sendMessage(player, "<prefix><#FB7185>Teleport failed or was cancelled.");
                }
            });
        });
    }

    private void cancelWarmup(UUID playerId, boolean notify, String message) {
        PendingWarmup pending = warmups.remove(playerId);
        if (pending == null) {
            return;
        }
        ScheduledHandle handle = pending.handle;
        if (handle != null) {
            handle.cancel();
        }
        if (notify && pending.player.isOnline() && message != null) {
            sendMessage(pending.player, message);
        }
    }

    // ---------------------------------------------------------------------
    // Random teleportation (Folia-safe async chunk loading)
    // ---------------------------------------------------------------------

    public void startRtp(Player player) {
        if (!enabled || ctx == null) {
            sendMessage(player, "<prefix><#FB7185>The teleport module is currently disabled.");
            return;
        }
        if (!hasPermission(player, PERM_RTP_USE)) {
            sendNoPermission(player, PERM_RTP_USE);
            return;
        }
        World world = player.getWorld();
        if (!config.isRtpWorldAllowed(world.getName())) {
            sendMessage(player, "<prefix><#FB7185>Random teleport is not available in this world.");
            return;
        }
        if (isCombatBlocked(player)) {
            sendMessage(player, "<prefix><#FB7185>You cannot teleport while in combat.");
            return;
        }
        UUID playerId = player.getUniqueId();
        if (!rtpInProgress.add(playerId)) {
            sendMessage(player, "<prefix><#FBBF24>Random teleport is already in progress.");
            return;
        }
        boolean bypassCooldown = ctx.permissions().hasExplicitBypass(
                player, "meloncore.cooldown.bypass", false);
        if (!bypassCooldown) {
            Duration remaining = ctx.cooldowns().remaining(RTP_COOLDOWN_BUCKET, playerId);
            if (!remaining.isZero()) {
                long seconds = Math.max(1L, remaining.toSeconds());
                sendMessage(player, "<prefix><#FBBF24>Please wait <#5CE65C><seconds>s <#FBBF24>before using /rtp again.",
                        Map.of("seconds", String.valueOf(seconds)));
                rtpInProgress.remove(playerId);
                return;
            }
        }
        sendMessage(player, "<prefix><#9CA3AF>Searching for a safe random location...");
        Location spawn = world.getSpawnLocation();
        int centerX = spawn.getBlockX();
        int centerZ = spawn.getBlockZ();
        attemptRtp(player, world, 0, centerX, centerZ, config.rtpMinRadius(), config.rtpMaxRadius());
    }

    private void attemptRtp(
            Player player,
            World world,
            int attempt,
            int centerX,
            int centerZ,
            int minRadius,
            int maxRadius
    ) {
        UUID playerId = player.getUniqueId();
        if (!enabled || !rtpInProgress.contains(playerId)) {
            return;
        }
        if (!player.isOnline() || player.getWorld() != world) {
            rtpInProgress.remove(playerId);
            return;
        }
        if (attempt >= config.rtpMaxAttempts()) {
            rtpInProgress.remove(playerId);
            sendMessage(player, "<prefix><#FB7185>Could not find a safe random location. Try again shortly.");
            return;
        }

        RtpSafety.Candidate candidate = RtpSafety.pickCandidate(
                ThreadLocalRandom.current(), centerX, centerZ, minRadius, maxRadius);
        int chunkX = candidate.x() >> 4;
        int chunkZ = candidate.z() >> 4;

        CompletableFuture<org.bukkit.Chunk> chunkFuture;
        try {
            chunkFuture = world.getChunkAtAsync(chunkX, chunkZ);
        } catch (RuntimeException ex) {
            scheduleRtpRetry(player, world, attempt + 1, centerX, centerZ, minRadius, maxRadius);
            return;
        }
        if (chunkFuture == null) {
            scheduleRtpRetry(player, world, attempt + 1, centerX, centerZ, minRadius, maxRadius);
            return;
        }

        chunkFuture.whenComplete((chunk, error) -> {
            if (!enabled || !rtpInProgress.contains(playerId)) {
                return;
            }
            if (error != null || chunk == null) {
                scheduleRtpRetry(player, world, attempt + 1, centerX, centerZ, minRadius, maxRadius);
                return;
            }
            PlatformScheduler scheduler = ctx.scheduler();
            scheduler.runRegion(world, chunkX, chunkZ, () -> {
                if (!enabled || !rtpInProgress.contains(playerId)) {
                    return;
                }
                Optional<Location> safe = RtpSafety.findSafeLocation(world, candidate.x(), candidate.z());
                if (safe.isPresent()) {
                    Location target = safe.get();
                    target.setYaw(ThreadLocalRandom.current().nextFloat() * 360.0f - 180.0f);
                    target.setPitch(0.0f);
                    scheduler.runEntity(player, () -> {
                        if (!enabled || !rtpInProgress.remove(playerId)) {
                            return;
                        }
                        if (!player.isOnline() || player.getWorld() != world) {
                            return;
                        }
                        if (isCombatBlocked(player)) {
                            sendMessage(player, "<prefix><#FB7185>You cannot teleport while in combat.");
                            return;
                        }
                        ctx.cooldowns().put(RTP_COOLDOWN_BUCKET, playerId,
                                Duration.ofSeconds(config.rtpCooldownSeconds()));
                        requestTeleport(player, target, "rtp");
                    });
                } else {
                    scheduleRtpRetry(player, world, attempt + 1, centerX, centerZ, minRadius, maxRadius);
                }
            });
        });
    }

    private void scheduleRtpRetry(
            Player player,
            World world,
            int nextAttempt,
            int centerX,
            int centerZ,
            int minRadius,
            int maxRadius
    ) {
        UUID playerId = player.getUniqueId();
        if (!enabled || !rtpInProgress.contains(playerId)) {
            return;
        }
        ctx.scheduler().runEntityDelayed(
                player,
                () -> attemptRtp(player, world, nextAttempt, centerX, centerZ, minRadius, maxRadius),
                () -> rtpInProgress.remove(playerId),
                1L
        );
    }

    // ---------------------------------------------------------------------
    // Listener callbacks
    // ---------------------------------------------------------------------

    void handleMove(PlayerMoveEvent event) {
        if (warmups.isEmpty()) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from == null || to == null) {
            return;
        }
        PendingWarmup pending = warmups.get(event.getPlayer().getUniqueId());
        if (pending == null) {
            return;
        }
        double threshold = config.warmupCancelMoveDistance();
        boolean movedWorlds = from.getWorld() != to.getWorld();
        if (movedWorlds || from.distanceSquared(to) > threshold * threshold) {
            cancelWarmup(pending.playerId, true, "<prefix><#FB7185>Teleport cancelled: you moved.");
        }
    }

    void handleDamage(EntityDamageEvent event) {
        if (warmups.isEmpty() || !(event.getEntity() instanceof Player player)) {
            return;
        }
        if (warmups.containsKey(player.getUniqueId())) {
            cancelWarmup(player.getUniqueId(), true, "<prefix><#FB7185>Teleport cancelled: you took damage.");
        }
    }

    void handleDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        cancelWarmup(player.getUniqueId(), false, null);
        if (manager != null) {
            manager.recordBack(player.getUniqueId(), player.getLocation());
        }
    }

    void handleRespawn(PlayerRespawnEvent event) {
        if (!enabled || manager == null || !config.respawnAtSpawn()) {
            return;
        }
        manager.spawnLocation().ifPresent(event::setRespawnLocation);
    }

    void handleQuit(Player player) {
        UUID playerId = player.getUniqueId();
        cancelWarmup(playerId, false, null);
        rtpInProgress.remove(playerId);
        tpaRequests.removeAllFor(playerId);
        if (manager != null) {
            manager.clearPlayerBack(playerId);
        }
    }

    private Player onlinePlayer(UUID playerId) {
        if (playerId == null || Bukkit.getServer() == null) {
            return null;
        }
        return Bukkit.getPlayer(playerId);
    }

    private Player onlinePlayerByName(String name) {
        if (name == null || name.isBlank() || Bukkit.getServer() == null) {
            return null;
        }
        return Bukkit.getPlayerExact(name);
    }

    private World resolveWorld(String worldName) {
        if (worldName == null || Bukkit.getServer() == null) {
            return null;
        }
        return Bukkit.getWorld(worldName);
    }

    private static String formatCoordinates(Location location) {
        return formatCoords(location.getX(), location.getY(), location.getZ());
    }

    private static String formatCoords(double x, double y, double z) {
        return String.format(Locale.ROOT, "%.2f, %.2f, %.2f", x, y, z);
    }

    private static final class PendingWarmup {
        private final Player player;
        private final UUID playerId;
        private final Location destination;
        private final String cause;
        private final boolean consumeBackOnSuccess;
        private volatile ScheduledHandle handle;

        private PendingWarmup(Player player, Location destination, String cause, boolean consumeBackOnSuccess) {
            this.player = player;
            this.playerId = player.getUniqueId();
            this.destination = destination;
            this.cause = cause;
            this.consumeBackOnSuccess = consumeBackOnSuccess;
        }
    }
}
