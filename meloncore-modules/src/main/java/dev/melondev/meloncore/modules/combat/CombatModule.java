package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.WorldRuleService;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Combat module: tagging and countdown display, combat-log punishment, combat restrictions,
 * global PvP toggle, damage/shield tweaks, and newbie/naked protection.
 * <p>
 * Folia-safe by construction: no legacy scheduler calls, no always-on per-player tasks, and
 * every per-player timed task is cancelled on tag end, death, quit, or module disable.
 */
public final class CombatModule implements MelonModule {

    public static final String MODULE_ID = "combat";
    public static final String BYPASS_PERMISSION = "meloncore.combat.bypass";
    public static final String PVP_TOGGLE_PERMISSION = "meloncore.pvp.toggle";
    public static final String ADMIN_PERMISSION = "meloncore.combat.admin";

    private record FlightState(boolean allowFlight, boolean wasFlying) {}

    private ModuleContext ctx;
    private volatile CombatConfig config = CombatConfig.defaults();
    private CombatTagService tagService;
    private CombatDisplayManager displays;
    private CombatBanStore banStore;
    private CombatServiceImpl service;
    private volatile boolean pvpEnabled = true;

    private final Map<UUID, FlightState> flightStates = new ConcurrentHashMap<>();
    private final Map<UUID, ScheduledHandle> expiryHandles = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> newbieDropped = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> nakedDropped = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> combatLogDeaths = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean pvpRegistered = new AtomicBoolean(false);

    @Override
    public String id() {
        return MODULE_ID;
    }

    @Override
    public String displayName() {
        return "Combat";
    }

    @Override
    public String description() {
        return "Combat tagging, logout punishment, combat restrictions, PvP toggle and damage tweaks";
    }

    @Override
    public void onEnable(ModuleContext context) {
        this.ctx = Objects.requireNonNull(context, "context");
        this.config = CombatConfig.parse(context.config());
        this.pvpEnabled = config.pvpDefaultEnabled();
        clearTransientState();

        this.tagService = new CombatTagService(
                Clock.systemUTC(),
                this::lookupPlayer,
                this::publishTagEvent
        );
        this.tagService.addListener(new CombatTagService.TagListener() {
            @Override
            public void onTagged(CombatTagSnapshot snapshot) {
                handleTagged(snapshot);
            }

            @Override
            public void onUntagged(UUID playerId) {
                handleUntagged(playerId);
            }
        });
        this.displays = new CombatDisplayManager(
                context.scheduler(),
                tagService,
                context.messages(),
                () -> this.config
        );
        this.banStore = new CombatBanStore(context.dataDir().resolve("combat-bans.yml"), context.storage());
        this.service = new CombatServiceImpl(this);

        context.registerListener(new CombatListener(this));
        context.services().register(CombatService.class, service);
        context.commands().registerSubCommand(new CombatCommand(this));
        registerStandalonePvp(context);
    }

    private void registerStandalonePvp(ModuleContext context) {
        if (context.plugin() == null || Bukkit.getServer() == null) {
            return;
        }
        try {
            CommandMap commandMap = Bukkit.getCommandMap();
            if (commandMap.getCommand("pvp") != null) {
                context.logger().warning("[MelonCore/Combat] A /pvp command already exists; standalone /pvp was not registered.");
                return;
            }
            context.commands().registerStandalone(new PvpCommand(this));
            pvpRegistered.set(true);
        } catch (Throwable ex) {
            context.logger().log(Level.WARNING, "[MelonCore/Combat] Could not register standalone /pvp command", ex);
        }
    }

    @Override
    public void onDisable() {
        ModuleContext context = this.ctx;
        CombatTagService currentTags = this.tagService;
        if (currentTags != null) {
            for (UUID playerId : List.copyOf(currentTags.taggedIds())) {
                currentTags.untag(playerId);
            }
            currentTags.clear();
        } else {
            for (UUID playerId : List.copyOf(expiryHandles.keySet())) {
                cancelExpiry(playerId);
            }
            for (UUID playerId : List.copyOf(flightStates.keySet())) {
                restoreFlight(playerId);
            }
        }
        if (displays != null) {
            displays.shutdown();
        }
        for (UUID playerId : List.copyOf(expiryHandles.keySet())) {
            cancelExpiry(playerId);
        }
        for (UUID playerId : List.copyOf(flightStates.keySet())) {
            restoreFlight(playerId);
        }
        clearTransientState();

        if (context != null) {
            context.commands().unregisterSubCommand("combat");
            if (pvpRegistered.compareAndSet(true, false)) {
                unregisterStandalonePvp();
            }
            CombatServiceImpl currentService = this.service;
            if (currentService != null) {
                ServiceRegistry services = context.services();
                Optional<CombatService> existing = services.find(CombatService.class);
                if (existing.isPresent() && existing.get() == currentService) {
                    services.unregister(CombatService.class);
                }
            }
        }
        this.tagService = null;
        this.displays = null;
        this.banStore = null;
        this.service = null;
    }

    private void unregisterStandalonePvp() {
        try {
            if (Bukkit.getServer() == null) {
                return;
            }
            CommandMap commandMap = Bukkit.getCommandMap();
            Command command = commandMap.getCommand("pvp");
            if (command != null) {
                command.unregister(commandMap);
            }
        } catch (Throwable ignored) {
            // Best effort on disable
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return CombatConfig.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        if (ctx == null) {
            this.config = CombatConfig.parse(validated);
            return;
        }
        CombatConfig previous = this.config;
        CombatConfig next = CombatConfig.parse(validated);
        this.config = next;

        if (previous.restrictions().blockFlight() && !next.restrictions().blockFlight()) {
            for (UUID playerId : List.copyOf(flightStates.keySet())) {
                restoreFlight(playerId);
            }
        } else if (next.restrictions().blockFlight() && tagService != null) {
            for (UUID playerId : tagService.taggedIds()) {
                Player player = lookupPlayer(playerId);
                if (player != null) {
                    runForPlayer(player, () -> {
                        if (isTagged(playerId) && !isBypassed(player)
                                && config.restrictions().blockFlight()) {
                            disableFlight(player);
                        }
                    });
                }
            }
        }

        if (displays != null && tagService != null) {
            displays.shutdown();
            for (UUID playerId : tagService.taggedIds()) {
                Player player = lookupPlayer(playerId);
                if (player != null && tagService.isInCombat(playerId)) {
                    displays.show(player);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Event support methods used by CombatListener
    // ------------------------------------------------------------------

    CombatConfig config() {
        return config;
    }

    CombatTagService tagService() {
        return tagService;
    }

    CombatBanStore banStore() {
        return banStore;
    }

    ModuleContext context() {
        return ctx;
    }

    boolean isPvpEnabled() {
        return pvpEnabled;
    }

    void setPvpEnabledDirect(boolean enabled) {
        this.pvpEnabled = enabled;
    }

    boolean isBypassed(Player player) {
        if (player == null || ctx == null) {
            return false;
        }
        try {
            return ctx.permissions().hasExplicitBypass(player, BYPASS_PERMISSION, config.allowOpBypass());
        } catch (Throwable ignored) {
            return false;
        }
    }

    boolean isCombatLogDeath(UUID playerId) {
        return playerId != null && combatLogDeaths.contains(playerId);
    }

    boolean isTagged(UUID playerId) {
        return tagService != null && tagService.isInCombat(playerId);
    }

    Optional<CombatTagSnapshot> getTag(UUID playerId) {
        return tagService == null ? Optional.empty() : tagService.getTag(playerId);
    }

    void untag(UUID playerId) {
        if (tagService != null && playerId != null) {
            tagService.untag(playerId);
        }
    }

    void handleTagged(CombatTagSnapshot snapshot) {
        UUID playerId = snapshot.playerId();
        Player player = lookupPlayer(playerId);
        if (player == null) {
            return;
        }
        runForPlayer(player, () -> {
            if (!isTagged(playerId)) {
                return;
            }
            CombatConfig cfg = this.config;
            boolean bypass = isBypassed(player);
            if (!bypass && cfg.restrictions().blockFlight()) {
                disableFlight(player);
            }
            if (!bypass && cfg.restrictions().blockElytra() && player.isGliding()) {
                try {
                    player.setGliding(false);
                } catch (Throwable ignored) {
                    // Player may not support gliding state right now
                }
            }
        });
        if (displays != null) {
            displays.show(player);
        }
        scheduleExpiry(player, snapshot.expiresAt());
    }

    void handleUntagged(UUID playerId) {
        cancelExpiry(playerId);
        if (displays != null) {
            displays.hideFor(playerId);
        }
        restoreFlight(playerId);
    }

    private void scheduleExpiry(Player player, Instant expiresAt) {
        UUID playerId = player.getUniqueId();
        cancelExpiry(playerId);
        long remainingMillis = expiresAt.toEpochMilli() - tagService.now().toEpochMilli();
        long delayTicks = Math.max(1L, (remainingMillis + 49L) / 50L);
        ScheduledHandle handle = ctx.scheduler().runEntityDelayed(
                player,
                () -> tagService.getTag(playerId),
                null,
                delayTicks
        );
        if (handle != null && !handle.isCancelled()) {
            expiryHandles.put(playerId, handle);
        }
    }

    private void cancelExpiry(UUID playerId) {
        ScheduledHandle handle = expiryHandles.remove(playerId);
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // Best effort
            }
        }
    }

    private void disableFlight(Player player) {
        UUID playerId = player.getUniqueId();
        if (flightStates.containsKey(playerId)) {
            return;
        }
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return;
        }
        boolean allowFlight = player.getAllowFlight();
        boolean wasFlying = player.isFlying();
        if (!allowFlight && !wasFlying) {
            return;
        }
        flightStates.put(playerId, new FlightState(allowFlight, wasFlying));
        try {
            player.setFlying(false);
            player.setAllowFlight(false);
        } catch (Throwable ignored) {
            flightStates.remove(playerId);
        }
    }

    private void restoreFlight(UUID playerId) {
        FlightState state = flightStates.remove(playerId);
        if (state == null) {
            return;
        }
        Player player = lookupPlayer(playerId);
        if (player == null || !player.isOnline()) {
            return;
        }
        runForPlayer(player, () -> {
            if (isTagged(playerId)) {
                // Re-tagged before the restore ran: retain the recorded pre-combat flight state.
                flightStates.putIfAbsent(playerId, state);
                return;
            }
            try {
                player.setAllowFlight(state.allowFlight());
                if (state.wasFlying() && state.allowFlight()) {
                    player.setFlying(true);
                }
            } catch (Throwable ignored) {
                // Player may have disconnected mid-restore
            }
        });
    }

    /**
     * Executes player mutations on the player's own region thread (Folia-safe), immediately when
     * already on that thread or when no server is running.
     */
    void runForPlayer(Player player, Runnable action) {
        if (player == null || action == null) {
            return;
        }
        try {
            if (Bukkit.getServer() == null || Bukkit.isOwnedByCurrentRegion(player)) {
                action.run();
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to entity scheduler
        }
        try {
            if (ctx != null) {
                ctx.scheduler().runEntity(player, action);
            }
        } catch (Throwable ignored) {
            // Player may have retired before the task could be scheduled
        }
    }

    // ------------------------------------------------------------------
    // Protection state
    // ------------------------------------------------------------------

    boolean isNewbieProtected(Player player) {
        CombatConfig cfg = config;
        if (!cfg.tweaks().newbieProtection().enabled() || player == null) {
            return false;
        }
        UUID playerId = player.getUniqueId();
        boolean dropped = newbieDropped.contains(playerId);
        if (!dropped && ctx != null) {
            try {
                YamlConfiguration data = ctx.playerData().getOrLoad(playerId);
                if (data.getBoolean("combat.newbie-protection-dropped", false)) {
                    newbieDropped.add(playerId);
                    dropped = true;
                }
            } catch (Throwable ignored) {
                // Treat storage failure as not dropped rather than silently granting immunity
            }
        }
        return CombatProtectionPolicy.isNewbieProtected(
                true,
                player.getFirstPlayed(),
                System.currentTimeMillis(),
                cfg.tweaks().newbieProtection().duration().toMillis(),
                dropped
        );
    }

    void dropNewbieProtection(Player player) {
        if (player == null || !config.tweaks().newbieProtection().dropOnAttack()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        if (newbieDropped.add(playerId) && ctx != null) {
            try {
                ctx.playerData().updateAndSave(playerId, yaml ->
                        yaml.set("combat.newbie-protection-dropped", true));
            } catch (Throwable ignored) {
                // Memory state still drops protection for this session
            }
        }
        send(player, "newbie-protection-dropped", Map.of());
    }

    boolean isNakedProtected(Player player) {
        CombatConfig cfg = config;
        if (!cfg.tweaks().nakedProtection().enabled() || player == null) {
            return false;
        }
        boolean dropped = nakedDropped.contains(player.getUniqueId());
        return CombatProtectionPolicy.isNakedProtected(true, dropped, wearingAnyArmor(player));
    }

    private static boolean wearingAnyArmor(Player player) {
        ItemStack[] armor = player.getInventory() == null ? null : player.getInventory().getArmorContents();
        if (armor == null) {
            return false;
        }
        for (ItemStack piece : armor) {
            if (piece != null && !piece.getType().isAir()) {
                return true;
            }
        }
        return false;
    }

    void dropNakedProtection(Player player) {
        if (player == null || !config.tweaks().nakedProtection().dropOnAttack()) {
            return;
        }
        nakedDropped.add(player.getUniqueId());
    }

    void clearSessionProtection(UUID playerId) {
        if (playerId == null) {
            return;
        }
        nakedDropped.remove(playerId);
    }

    // ------------------------------------------------------------------
    // Combat-log handling
    // ------------------------------------------------------------------

    void handleQuit(Player player) {
        UUID playerId = player.getUniqueId();
        try {
            Optional<CombatTagSnapshot> tag = getTag(playerId);
            if (tag.isPresent() && config.logging().enabled() && !isBypassed(player)) {
                punishCombatLogout(player, tag.get());
            }
        } catch (Throwable ex) {
            if (ctx != null) {
                ctx.logger().log(Level.WARNING, "[MelonCore/Combat] Failed handling combat logout for " + player.getName(), ex);
            }
        } finally {
            untag(playerId);
            cancelExpiry(playerId);
            restoreFlight(playerId);
            if (displays != null) {
                displays.hideFor(playerId);
            }
            nakedDropped.remove(playerId);
            newbieDropped.remove(playerId);
            combatLogDeaths.remove(playerId);
        }
    }

    private void punishCombatLogout(Player player, CombatTagSnapshot tag) {
        CombatConfig.LoggingConfig logging = config.logging();
        UUID playerId = player.getUniqueId();
        Location location = player.getLocation() == null ? null : player.getLocation().clone();

        boolean droppedInventory = false;
        if (logging.dropInventory()) {
            PlayerInventory inventory = player.getInventory();
            if (inventory != null && location != null && location.getWorld() != null) {
                ItemStack[] contents = inventory.getContents();
                if (contents != null) {
                    for (ItemStack stack : contents) {
                        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
                            continue;
                        }
                        Item dropped = location.getWorld().dropItemNaturally(location, stack.clone());
                        if (dropped != null) {
                            droppedInventory = true;
                        }
                    }
                }
                inventory.clear();
            }
        }

        boolean droppedXp = false;
        if (logging.dropXp()) {
            int totalExp = Math.max(0, player.getTotalExperience());
            if (totalExp > 0 && location != null && location.getWorld() != null) {
                location.getWorld().spawn(location, ExperienceOrb.class, orb -> orb.setExperience(totalExp));
                droppedXp = true;
            }
            player.setTotalExperience(0);
            player.setLevel(0);
            player.setExp(0f);
        }

        if (logging.lightningEffect() && location != null && location.getWorld() != null) {
            try {
                location.getWorld().strikeLightningEffect(location);
            } catch (Throwable ignored) {
                // Cosmetic only
            }
        }

        combatLogDeaths.add(playerId);
        try {
            if (!player.isDead() && player.getHealth() > 0.0) {
                player.setHealth(0.0);
            }
        } catch (Throwable ignored) {
            // Player may already be removed by quit handling on some implementations
        } finally {
            combatLogDeaths.remove(playerId);
        }

        broadcast("logout-broadcast", Map.of(
                "player", player.getName(),
                "world", location != null && location.getWorld() != null ? location.getWorld().getName() : "-"
        ));

        boolean banned = false;
        if (logging.ban().enabled()) {
            Instant expiresAt = tagService.now().plus(logging.ban().duration());
            if (banStore != null) {
                banStore.put(playerId, player.getName(), expiresAt, logging.ban().reason());
                banned = true;
            }
        }

        if (ctx != null) {
            ctx.auditLog().record(
                    null,
                    "CombatSystem",
                    MODULE_ID,
                    "combat-logout",
                    player.getName(),
                    "reason=" + tag.reason()
                            + "; inventoryDropped=" + droppedInventory
                            + "; xpDropped=" + droppedXp
                            + "; banned=" + banned
            );
        }
    }

    void handleJoin(Player player) {
        UUID playerId = player.getUniqueId();
        CombatBanStore store = banStore;
        Instant now = tagService == null ? Instant.now() : tagService.now();
        if (store != null) {
            Optional<CombatBanStore.BanRecord> active = store.activeBan(playerId, now);
            if (active.isPresent()) {
                CombatBanStore.BanRecord ban = active.get();
                Map<String, String> placeholders = Map.of(
                        "seconds", String.valueOf(Math.max(1L, ban.remainingSeconds(now))),
                        "reason", ban.reason()
                );
                try {
                    player.kick(render("ban-message", placeholders));
                } catch (Throwable ignored) {
                    // Best effort kick
                }
                notifyStaff("rejoin-banned-staff", Map.of("player", player.getName()));
                if (ctx != null) {
                    ctx.auditLog().record(null, "CombatSystem", MODULE_ID, "combat-ban-block",
                            player.getName(), "remainingSeconds=" + ban.remainingSeconds(now));
                }
                return;
            }
            Optional<CombatBanStore.BanRecord> expired = store.consumeExpired(playerId, now);
            if (expired.isPresent()) {
                send(player, "ban-expired", Map.of());
                if (config.logging().notifyStaffOnRejoin()) {
                    notifyStaff("rejoin-staff", Map.of("player", player.getName()));
                }
                if (ctx != null) {
                    ctx.auditLog().record(null, "CombatSystem", MODULE_ID, "combat-ban-expired",
                            player.getName(), "expiredAt=" + expired.get().expiresAt());
                }
            }
        }

        if (config.tweaks().newbieProtection().enabled() && ctx != null) {
            try {
                YamlConfiguration data = ctx.playerData().getOrLoad(playerId);
                if (data.getBoolean("combat.newbie-protection-dropped", false)) {
                    newbieDropped.add(playerId);
                }
            } catch (Throwable ignored) {
                // Non-fatal
            }
        }
        nakedDropped.remove(playerId);

        if (tagService != null) {
            tagService.getTag(playerId).ifPresent(this::handleTagged);
        }
    }

    // ------------------------------------------------------------------
    // Commands
    // ------------------------------------------------------------------

    void sendCombatStatus(CommandSender sender) {
        send(sender, "combat-status-header", Map.of());
        send(sender, "combat-status-pvp", Map.of("state", pvpEnabled ? "ENABLED" : "DISABLED"));
        int taggedCount = tagService == null ? 0 : tagService.activeCount();
        send(sender, "combat-status-tagged-count", Map.of("count", String.valueOf(taggedCount)));
        if (sender instanceof Player player) {
            Optional<CombatTagSnapshot> tag = getTag(player.getUniqueId());
            if (tag.isPresent()) {
                long seconds = Math.max(1L, tag.get().remainingSeconds(
                        tagService == null ? Instant.now() : tagService.now()));
                send(sender, "combat-status-self", Map.of(
                        "seconds", String.valueOf(seconds),
                        "reason", tag.get().reason()
                ));
            } else {
                send(sender, "combat-status-self-none", Map.of());
            }
        }
    }

    void togglePvpFromCommand(CommandSender sender, String requested) {
        boolean target;
        String normalized = requested == null ? "toggle" : requested.toLowerCase(java.util.Locale.ROOT);
        switch (normalized) {
            case "on", "enable", "true" -> target = true;
            case "off", "disable", "false" -> target = false;
            case "toggle" -> target = !pvpEnabled;
            default -> {
                send(sender, "pvp-usage", Map.of());
                return;
            }
        }
        boolean previous = pvpEnabled;
        pvpEnabled = target;
        String actorName = sender == null ? "Console" : sender.getName();
        UUID actorId = sender instanceof Player player ? player.getUniqueId() : null;
        broadcast(target ? "pvp-broadcast-enabled" : "pvp-broadcast-disabled",
                Map.of("player", actorName));
        if (ctx != null) {
            ctx.auditLog().record(
                    actorId,
                    actorName,
                    MODULE_ID,
                    "pvp-toggle",
                    String.valueOf(target),
                    "previous=" + previous
            );
        }
    }

    void untagPlayerFromCommand(CommandSender sender, String targetName) {
        Player target = null;
        if (targetName != null && !targetName.isBlank()) {
            try {
                target = Bukkit.getPlayerExact(targetName);
                if (target == null) {
                    target = Bukkit.getPlayer(UUID.fromString(targetName));
                }
            } catch (Throwable ignored) {
                target = null;
            }
        }
        if (target == null) {
            send(sender, "player-not-found", Map.of("player", targetName == null ? "" : targetName));
            return;
        }
        boolean wasTagged = untagAndReport(target);
        if (!wasTagged) {
            send(sender, "untag-none", Map.of("player", target.getName()));
            return;
        }
        send(sender, "untag-success", Map.of("player", target.getName()));
        send(target, "untag-target", Map.of());
        if (ctx != null) {
            ctx.auditLog().record(
                    sender instanceof Player player ? player.getUniqueId() : null,
                    sender == null ? "Console" : sender.getName(),
                    MODULE_ID,
                    "untag",
                    target.getName(),
                    "manual-untag"
            );
        }
    }

    private boolean untagAndReport(Player target) {
        if (tagService == null) {
            return false;
        }
        return tagService.untag(target.getUniqueId());
    }

    // ------------------------------------------------------------------
    // Shared helpers
    // ------------------------------------------------------------------

    void send(CommandSender sender, String key, Map<String, String> placeholders) {
        if (sender == null || ctx == null) {
            return;
        }
        sender.sendMessage(render(key, placeholders));
    }

    void send(Player player, String key, Map<String, String> placeholders) {
        if (player == null || ctx == null) {
            return;
        }
        player.sendMessage(render(key, placeholders));
    }

    void broadcast(String key, Map<String, String> placeholders) {
        if (ctx == null) {
            return;
        }
        net.kyori.adventure.text.Component component = render(key, placeholders);
        try {
            if (Bukkit.getServer() != null) {
                Bukkit.getServer().broadcast(component);
            }
        } catch (Throwable ignored) {
            // Broadcast is best effort in trimmed test environments
        }
    }

    void notifyStaff(String key, Map<String, String> placeholders) {
        if (ctx == null) {
            return;
        }
        net.kyori.adventure.text.Component component = render(key, placeholders);
        try {
            if (Bukkit.getServer() == null) {
                return;
            }
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (ctx.permissions().has(online, ADMIN_PERMISSION)) {
                    online.sendMessage(component);
                }
            }
            ctx.logger().info("[MelonCore/Combat] " + net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                    .plainText().serialize(component));
        } catch (Throwable ignored) {
            // Best effort staff notification
        }
    }

    net.kyori.adventure.text.Component render(String key, Map<String, String> placeholders) {
        if (ctx == null) {
            return net.kyori.adventure.text.Component.empty();
        }
        String template = config.message(key);
        return ctx.messages().parse(template, placeholders == null ? Map.of() : placeholders);
    }

    Optional<RegionBarrierProvider> regionBarrierProvider() {
        if (ctx == null) {
            return Optional.empty();
        }
        return ctx.services().find(RegionBarrierProvider.class);
    }

    private Player lookupPlayer(UUID playerId) {
        if (playerId == null) {
            return null;
        }
        try {
            if (Bukkit.getServer() != null) {
                return Bukkit.getPlayer(playerId);
            }
        } catch (Throwable ignored) {
            // No server available
        }
        return null;
    }

    private boolean publishTagEvent(dev.melondev.meloncore.api.event.MelonCombatTagEvent event) {
        try {
            if (Bukkit.getServer() == null) {
                return false;
            }
            Bukkit.getPluginManager().callEvent(event);
            return event.isCancelled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void clearTransientState() {
        flightStates.clear();
        expiryHandles.clear();
        newbieDropped.clear();
        nakedDropped.clear();
        combatLogDeaths.clear();
    }

    // ------------------------------------------------------------------
    // CombatService implementation
    // ------------------------------------------------------------------

    private static final class CombatServiceImpl implements CombatService {

        private final CombatModule module;

        private CombatServiceImpl(CombatModule module) {
            this.module = module;
        }

        @Override
        public boolean isInCombat(UUID playerId) {
            CombatTagService tags = module.tagService;
            return tags != null && tags.isInCombat(playerId);
        }

        @Override
        public Optional<CombatTagSnapshot> getTag(UUID playerId) {
            CombatTagService tags = module.tagService;
            return tags == null ? Optional.empty() : tags.getTag(playerId);
        }

        @Override
        public void tag(UUID playerId, UUID opponentId, Duration duration, String reason) {
            CombatTagService tags = module.tagService;
            if (tags == null) {
                return;
            }
            tags.tagById(playerId, opponentId, duration, reason);
        }

        @Override
        public void untag(UUID playerId) {
            CombatTagService tags = module.tagService;
            if (tags != null) {
                tags.untag(playerId);
            }
        }

        @Override
        public boolean isPvpEnabled() {
            return module.pvpEnabled;
        }

        @Override
        public void setPvpEnabled(boolean enabled) {
            module.pvpEnabled = enabled;
        }

        @Override
        public boolean isGraceActive() {
            return graceRuleService().map(WorldRuleService::isGracePeriodActive).orElse(false);
        }

        @Override
        public long graceRemainingSeconds() {
            return graceRuleService().map(WorldRuleService::graceRemainingSeconds).orElse(0L);
        }

        private Optional<WorldRuleService> graceRuleService() {
            ModuleContext context = module.ctx;
            if (context == null) {
                return Optional.empty();
            }
            try {
                return context.services().find(WorldRuleService.class);
            } catch (Throwable ignored) {
                return Optional.empty();
            }
        }
    }
}
