package dev.melondev.meloncore.modules.moderation;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import dev.melondev.meloncore.api.event.MelonPunishmentEvent;
import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.api.model.PunishmentRecord;
import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.MelonMenuHolder;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import io.papermc.paper.block.TileStateInventoryHolder;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/**
 * Full moderation suite for MelonCore: punishments, vanish, live/offline inventory and
 * ender chest inspection, freeze, staff chat, broadcast, command blocker, chat filter,
 * maintenance mode, Whitelist+, and the staff audit log viewer.
 */
public final class ModerationModule implements MelonModule, ModerationService, Listener {

    public static final String EXEMPT_PERMISSION = "meloncore.mod.exempt";
    public static final String EXEMPT_BYPASS_PERMISSION = "meloncore.mod.exempt.bypass";
    public static final String CMD_BLOCKER_BYPASS = "meloncore.mod.cmdblocker.bypass";
    public static final String CHAT_FILTER_BYPASS = "meloncore.mod.chatfilter.bypass";
    public static final String VANISH_USE = "meloncore.vanish.use";
    public static final String VANISH_SEE = "meloncore.vanish.see";
    public static final String INVSEE_VIEW = "meloncore.invsee.view";
    public static final String INVSEE_EDIT = "meloncore.invsee.edit";
    public static final String INVSEE_EXEMPT = "meloncore.invsee.exempt";
    public static final String ENDERSEE_VIEW = "meloncore.endersee.view";
    public static final String ENDERSEE_EDIT = "meloncore.endersee.edit";
    public static final String ENDERSEE_EXEMPT = "meloncore.endersee.exempt";
    public static final String STAFF_CHAT_PERMISSION = "meloncore.staff.chat";
    public static final String MAINTENANCE_BYPASS = "meloncore.mod.maintenance.bypass";
    public static final String WHITELIST_BYPASS = "meloncore.mod.whitelist.bypass";

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private ModuleContext ctx;
    private ModerationConfig config = ModerationConfig.defaults();
    private PunishmentStore punishmentStore = new PunishmentStore();
    private WhitelistPlusStore whitelistStore = new WhitelistPlusStore();
    private ChatFilter chatFilter = new ChatFilter(List.of(), 0L);
    private java.nio.file.Path punishmentsPath;
    private java.nio.file.Path whitelistPath;

    private final Set<UUID> vanished = ConcurrentHashMap.newKeySet();
    private final Set<UUID> frozen = ConcurrentHashMap.newKeySet();
    private final Set<UUID> staffChatToggled = ConcurrentHashMap.newKeySet();

    private volatile boolean enabled;
    private volatile boolean maintenanceEnabled;
    private volatile boolean whitelistEnabled;
    private boolean commandsRegistered;
    private ScheduledHandle expiryTask;

    public record Target(UUID uuid, String name, Player online) {}

    @Override
    public String id() {
        return "moderation";
    }

    @Override
    public String displayName() {
        return "Moderation";
    }

    @Override
    public String description() {
        return "Punishments, vanish, inventory inspection, staff tools, chat filter, and maintenance.";
    }

    @Override
    public void onEnable(ModuleContext context) {
        this.ctx = context;
        this.config = ModerationConfig.from(context.config());
        this.maintenanceEnabled = config.maintenanceEnabled();
        this.whitelistEnabled = config.whitelistEnabled();
        this.punishmentsPath = context.dataDir().resolve("punishments.yml");
        this.whitelistPath = context.dataDir().resolve("whitelist-plus.yml");

        this.punishmentStore = new PunishmentStore();
        this.punishmentStore.load(context.storage().loadSafe(punishmentsPath));
        this.whitelistStore = new WhitelistPlusStore();
        this.whitelistStore.load(context.storage().loadSafe(whitelistPath));
        this.chatFilter = new ChatFilter(config.blockedWords(), config.chatCooldownMillis());

        context.registerListener(this);
        registerCommands();
        context.services().register(ModerationService.class, this);
        this.expiryTask = context.scheduler().runGlobalTimer(this::expirePunishments, 100L, 6000L);
        this.enabled = true;
    }

    @Override
    public void onDisable() {
        this.enabled = false;
        if (expiryTask != null) {
            expiryTask.cancel();
            expiryTask = null;
        }
        restoreAllVanished();
        closeInspectMenus();
        vanished.clear();
        frozen.clear();
        staffChatToggled.clear();
        chatFilter.clearAll();
        if (ctx != null) {
            ctx.services().find(ModerationService.class).ifPresent(service -> {
                if (service == this) {
                    ctx.services().unregister(ModerationService.class);
                }
            });
            ctx.commands().unregisterSubCommand("maintenance");
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return ModerationConfig.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validatedConfig) {
        this.config = ModerationConfig.from(validatedConfig);
        this.maintenanceEnabled = config.maintenanceEnabled();
        this.whitelistEnabled = config.whitelistEnabled();
        this.chatFilter = new ChatFilter(config.blockedWords(), config.chatCooldownMillis());
    }

    // ---------------------------------------------------------------------
    // ModerationService implementation
    // ---------------------------------------------------------------------

    @Override
    public boolean isVanished(UUID playerId) {
        return playerId != null && vanished.contains(playerId);
    }

    @Override
    public boolean isMuted(UUID playerId) {
        return playerId != null && activeMute(playerId).isPresent();
    }

    @Override
    public boolean isFrozen(UUID playerId) {
        return playerId != null && frozen.contains(playerId);
    }

    @Override
    public Optional<PunishmentRecord> activeMute(UUID playerId) {
        if (playerId == null || punishmentStore == null) {
            return Optional.empty();
        }
        return punishmentStore.activeMute(playerId, Instant.now());
    }

    @Override
    public Optional<PunishmentRecord> activeBan(UUID playerId) {
        if (playerId == null || punishmentStore == null) {
            return Optional.empty();
        }
        return punishmentStore.activeBan(playerId, Instant.now());
    }

    @Override
    public List<PunishmentRecord> history(UUID playerId) {
        if (playerId == null || punishmentStore == null) {
            return List.of();
        }
        return punishmentStore.history(playerId);
    }

    @Override
    public boolean isMaintenanceEnabled() {
        return maintenanceEnabled;
    }

    @Override
    public List<AuditEntry> recentAuditEntries(int limit) {
        if (ctx == null) {
            return List.of();
        }
        return ctx.auditLog().recent(limit);
    }

    // ---------------------------------------------------------------------
    // Public GUI entry points
    // ---------------------------------------------------------------------

    public void openAuditLog(Player player) {
        if (player == null || ctx == null) {
            return;
        }
        ctx.gui().open(player, new AuditLogMenu(
                ctx.messages(),
                ctx.gui(),
                ctx.auditLog(),
                () -> openModerationTools(player)
        ));
    }

    public void openModerationTools(Player player) {
        if (player == null || ctx == null) {
            return;
        }
        ctx.gui().open(player, new ModerationToolsMenu(
                ctx.messages(),
                this::toggleVanishFromMenu,
                p -> toggleStaffChat(p, p),
                this::openAuditLog,
                p -> {
                    boolean next = !maintenanceEnabled;
                    setMaintenance(p, next);
                }
        ));
    }

    // ---------------------------------------------------------------------
    // Commands
    // ---------------------------------------------------------------------

    private void registerCommands() {
        if (!commandsRegistered) {
            commandsRegistered = true;
            ctx.commands().registerStandalone(command("ban", List.of(),
                    "Permanently ban a player", "/ban <player> [reason]",
                    "meloncore.mod.ban", false,
                    (sender, args) -> handleBan(sender, args, false), this::tabPlayers));
            ctx.commands().registerStandalone(command("tempban", List.of(),
                    "Temporarily ban a player", "/tempban <player> <duration> [reason]",
                    "meloncore.mod.tempban", false,
                    (sender, args) -> handleBan(sender, args, true), this::tabTempban));
            ctx.commands().registerStandalone(command("unban", List.of(),
                    "Revoke an active ban", "/unban <player>",
                    "meloncore.mod.unban", false,
                    this::handleUnban, this::tabPlayers));
            ctx.commands().registerStandalone(command("kick", List.of(),
                    "Kick an online player", "/kick <player> [reason]",
                    "meloncore.mod.kick", false,
                    this::handleKick, this::tabPlayers));
            ctx.commands().registerStandalone(command("mute", List.of(),
                    "Mute a player permanently or temporarily", "/mute <player> [duration] [reason]",
                    "meloncore.mod.mute", false,
                    this::handleMute, this::tabTempban));
            ctx.commands().registerStandalone(command("unmute", List.of(),
                    "Revoke an active mute", "/unmute <player>",
                    "meloncore.mod.unmute", false,
                    this::handleUnmute, this::tabPlayers));
            ctx.commands().registerStandalone(command("warn", List.of(),
                    "Warn a player and record it in history", "/warn <player> <reason>",
                    "meloncore.mod.warn", false,
                    this::handleWarn, this::tabPlayers));
            ctx.commands().registerStandalone(command("history", List.of(),
                    "Show punishment history for a player", "/history <player>",
                    "meloncore.mod.history", false,
                    this::handleHistory, this::tabPlayers));
            ctx.commands().registerStandalone(command("vanish", List.of(),
                    "Toggle vanish mode", "/vanish",
                    VANISH_USE, true,
                    this::handleVanish, (sender, args) -> List.of()));
            ctx.commands().registerStandalone(command("invsee", List.of(),
                    "Inspect a player's inventory", "/invsee <player>",
                    INVSEE_VIEW, true,
                    (sender, args) -> handleInspect(sender, args, false), this::tabPlayers));
            ctx.commands().registerStandalone(command("endersee", List.of(),
                    "Inspect a player's ender chest", "/endersee <player>",
                    ENDERSEE_VIEW, true,
                    (sender, args) -> handleInspect(sender, args, true), this::tabPlayers));
            ctx.commands().registerStandalone(command("freeze", List.of(),
                    "Freeze or unfreeze an online player", "/freeze <player>",
                    "meloncore.mod.freeze", false,
                    this::handleFreeze, this::tabPlayers));
            ctx.commands().registerStandalone(command("staffchat", List.of("sc"),
                    "Send a message to staff or toggle staff chat", "/staffchat [message]",
                    STAFF_CHAT_PERMISSION, false,
                    this::handleStaffChat, (sender, args) -> List.of()));
            ctx.commands().registerStandalone(command("broadcast", List.of("bc"),
                    "Broadcast a message to the server", "/broadcast [chat|title|actionbar] <message>",
                    "meloncore.mod.broadcast", false,
                    this::handleBroadcast, (sender, args) -> args.length <= 1
                            ? List.of("chat", "title", "actionbar") : List.of()));
            ctx.commands().registerStandalone(command("whitelistplus", List.of("wlplus"),
                    "Manage the Whitelist+ access list", "/whitelistplus <add|remove|list|on|off> [player]",
                    "meloncore.mod.whitelist", false,
                    this::handleWhitelist, this::tabWhitelist));
            ctx.commands().registerStandalone(command("auditlog", List.of("audit"),
                    "Open the staff audit log viewer", "/auditlog",
                    "meloncore.audit.view", true,
                    (sender, args) -> openAuditLog((Player) sender), (sender, args) -> List.of()));
            ctx.commands().registerStandalone(command("modtools", List.of(),
                    "Open the moderation tools menu", "/modtools",
                    "meloncore.mod.tools", true,
                    (sender, args) -> openModerationTools((Player) sender), (sender, args) -> List.of()));
        }

        ctx.commands().registerSubCommand(new MelonSubCommand() {
            @Override public String name() { return "maintenance"; }
            @Override public String description() { return "Toggle or inspect server maintenance mode"; }
            @Override public String usage() { return "/melon maintenance <on|off>"; }
            @Override public String permission() { return "meloncore.mod.maintenance"; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                handleMaintenance(sender, args);
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String[] args) {
                return args.length <= 1 ? List.of("on", "off") : List.of();
            }
        });
    }

    private MelonSubCommand command(
            String name,
            List<String> aliases,
            String description,
            String usage,
            String permission,
            boolean playerOnly,
            BiConsumer<CommandSender, String[]> executor,
            BiFunction<CommandSender, String[], List<String>> tab
    ) {
        return new MelonSubCommand() {
            @Override public String name() { return name; }
            @Override public List<String> aliases() { return aliases; }
            @Override public String description() { return description; }
            @Override public String usage() { return usage; }
            @Override public String permission() { return permission; }
            @Override public boolean playerOnly() { return playerOnly; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                if (!enabled) {
                    send(sender, "<prefix><#FB7185>The moderation module is currently disabled.");
                    return;
                }
                executor.accept(sender, args);
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String[] args) {
                return tab == null ? List.of() : tab.apply(sender, args);
            }
        };
    }

    private List<String> tabPlayers(CommandSender sender, String[] args) {
        if (args.length != 1 || Bukkit.getServer() == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }
        return names;
    }

    private List<String> tabTempban(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return tabPlayers(sender, args);
        }
        if (args.length == 2) {
            return List.of("10m", "2h", "7d");
        }
        return List.of();
    }

    private List<String> tabWhitelist(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("add", "remove", "list", "on", "off");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove"))) {
            return tabPlayers(sender, new String[]{args[1]});
        }
        return List.of();
    }

    // ---------------------------------------------------------------------
    // Punishment commands
    // ---------------------------------------------------------------------

    private void handleBan(CommandSender sender, String[] args, boolean temporary) {
        if (temporary && args.length < 2) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/tempban <player> <duration> [reason]");
            return;
        }
        if (!temporary && args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/ban <player> [reason]");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            send(sender, "<prefix><#FB7185>Unknown player: <#E5E7EB><player>", Map.of("player", args[0]));
            return;
        }
        Duration duration = null;
        int reasonStart = 1;
        if (temporary) {
            try {
                duration = DurationParser.parse(args[1]);
            } catch (IllegalArgumentException ex) {
                send(sender, "<prefix><#FB7185>Invalid duration: <#E5E7EB><error>",
                        Map.of("error", ex.getMessage() == null ? args[1] : ex.getMessage()));
                return;
            }
            reasonStart = 2;
        }
        String reason = joinFrom(args, reasonStart, config.defaultBanReason());
        if (isBlockedByExemption(sender, target)) {
            send(sender, "<prefix><#FB7185><player> is protected by moderation exemption.",
                    Map.of("player", target.name()));
            return;
        }
        Instant now = Instant.now();
        if (punishmentStore.activeBan(target.uuid(), now).isPresent()) {
            send(sender, "<prefix><#FB7185><player> is already banned.", Map.of("player", target.name()));
            return;
        }
        PunishmentRecord record = new PunishmentRecord(
                UUID.randomUUID().toString(),
                temporary ? PunishmentRecord.Type.TEMPBAN : PunishmentRecord.Type.BAN,
                target.uuid(),
                target.name(),
                actorId(sender),
                sender.getName(),
                reason,
                now,
                duration == null ? null : now.plus(duration),
                true,
                null,
                null
        );
        if (!firePunishment(record)) {
            send(sender, "<prefix><#FB7185>The punishment event was cancelled.");
            return;
        }
        punishmentStore.add(record);
        savePunishments();
        audit(sender, temporary ? "tempban" : "ban", target.name(),
                "reason=" + reason + (duration == null ? " permanent" : " duration=" + DurationParser.format(duration)));
        send(sender, "<prefix><#5CE65C>Banned <#E5E7EB><player><#5CE65C> (<#9CA3AF><duration><#5CE65C>): <#E5E7EB><reason>",
                Map.of(
                        "player", target.name(),
                        "duration", duration == null ? "permanent" : DurationParser.format(duration),
                        "reason", reason
                ));
        if (target.online() != null) {
            Player onlineTarget = target.online();
            ctx.scheduler().runEntity(onlineTarget, () -> {
                if (onlineTarget.isOnline()) {
                    onlineTarget.kick(banScreen(record));
                }
            });
        }
    }

    private void handleUnban(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/unban <player>");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            send(sender, "<prefix><#FB7185>Unknown player: <#E5E7EB><player>", Map.of("player", args[0]));
            return;
        }
        Instant now = Instant.now();
        if (punishmentStore.activeBan(target.uuid(), now).isEmpty()) {
            send(sender, "<prefix><#FB7185><player> does not have an active ban.", Map.of("player", target.name()));
            return;
        }
        int revoked = punishmentStore.revoke(target.uuid(),
                Set.of(PunishmentRecord.Type.BAN, PunishmentRecord.Type.TEMPBAN), sender.getName(), now);
        savePunishments();
        audit(sender, "unban", target.name(), "revoked=" + revoked);
        send(sender, "<prefix><#5CE65C>Unbanned <#E5E7EB><player><#5CE65C>.", Map.of("player", target.name()));
    }

    private void handleKick(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/kick <player> [reason]");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null || target.online() == null) {
            send(sender, "<prefix><#FB7185><player> is not online.", Map.of("player", args[0]));
            return;
        }
        if (isBlockedByExemption(sender, target)) {
            send(sender, "<prefix><#FB7185><player> is protected by moderation exemption.",
                    Map.of("player", target.name()));
            return;
        }
        String reason = joinFrom(args, 1, config.defaultKickReason());
        Instant now = Instant.now();
        PunishmentRecord record = new PunishmentRecord(
                UUID.randomUUID().toString(),
                PunishmentRecord.Type.KICK,
                target.uuid(),
                target.name(),
                actorId(sender),
                sender.getName(),
                reason,
                now,
                null,
                false,
                now,
                sender.getName()
        );
        if (!firePunishment(record)) {
            send(sender, "<prefix><#FB7185>The punishment event was cancelled.");
            return;
        }
        punishmentStore.add(record);
        savePunishments();
        audit(sender, "kick", target.name(), "reason=" + reason);
        send(sender, "<prefix><#5CE65C>Kicked <#E5E7EB><player><#5CE65C>: <#E5E7EB><reason>",
                Map.of("player", target.name(), "reason", reason));
        Player onlineTarget = target.online();
        ctx.scheduler().runEntity(onlineTarget, () -> {
            if (onlineTarget.isOnline()) {
                onlineTarget.kick(ctx.messages().parse(
                        "<#FB7185><bold>You were kicked from the server</bold>\n<#9CA3AF>Reason: <#E5E7EB><reason>",
                        Map.of("reason", reason)));
            }
        });
    }

    private void handleMute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/mute <player> [duration] [reason]");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            send(sender, "<prefix><#FB7185>Unknown player: <#E5E7EB><player>", Map.of("player", args[0]));
            return;
        }
        if (isBlockedByExemption(sender, target)) {
            send(sender, "<prefix><#FB7185><player> is protected by moderation exemption.",
                    Map.of("player", target.name()));
            return;
        }
        Duration duration = null;
        String reason;
        if (args.length >= 2) {
            Optional<Duration> parsed = DurationParser.parseOptional(args[1]);
            if (parsed.isPresent()) {
                duration = parsed.get();
                reason = joinFrom(args, 2, config.defaultMuteReason());
            } else {
                reason = joinFrom(args, 1, config.defaultMuteReason());
            }
        } else {
            reason = config.defaultMuteReason();
        }
        Instant now = Instant.now();
        if (punishmentStore.activeMute(target.uuid(), now).isPresent()) {
            send(sender, "<prefix><#FB7185><player> is already muted.", Map.of("player", target.name()));
            return;
        }
        PunishmentRecord record = new PunishmentRecord(
                UUID.randomUUID().toString(),
                duration == null ? PunishmentRecord.Type.MUTE : PunishmentRecord.Type.TEMPMUTE,
                target.uuid(),
                target.name(),
                actorId(sender),
                sender.getName(),
                reason,
                now,
                duration == null ? null : now.plus(duration),
                true,
                null,
                null
        );
        if (!firePunishment(record)) {
            send(sender, "<prefix><#FB7185>The punishment event was cancelled.");
            return;
        }
        punishmentStore.add(record);
        savePunishments();
        audit(sender, duration == null ? "mute" : "tempmute", target.name(),
                "reason=" + reason + (duration == null ? " permanent" : " duration=" + DurationParser.format(duration)));
        send(sender, "<prefix><#5CE65C>Muted <#E5E7EB><player><#5CE65C> (<#9CA3AF><duration><#5CE65C>): <#E5E7EB><reason>",
                Map.of(
                        "player", target.name(),
                        "duration", duration == null ? "permanent" : DurationParser.format(duration),
                        "reason", reason
                ));
        if (target.online() != null) {
            target.online().sendMessage(muteScreen(record));
        }
    }

    private void handleUnmute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/unmute <player>");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            send(sender, "<prefix><#FB7185>Unknown player: <#E5E7EB><player>", Map.of("player", args[0]));
            return;
        }
        Instant now = Instant.now();
        if (punishmentStore.activeMute(target.uuid(), now).isEmpty()) {
            send(sender, "<prefix><#FB7185><player> is not muted.", Map.of("player", target.name()));
            return;
        }
        int revoked = punishmentStore.revoke(target.uuid(),
                Set.of(PunishmentRecord.Type.MUTE, PunishmentRecord.Type.TEMPMUTE), sender.getName(), now);
        savePunishments();
        audit(sender, "unmute", target.name(), "revoked=" + revoked);
        send(sender, "<prefix><#5CE65C>Unmuted <#E5E7EB><player><#5CE65C>.", Map.of("player", target.name()));
    }

    private void handleWarn(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/warn <player> <reason>");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            send(sender, "<prefix><#FB7185>Unknown player: <#E5E7EB><player>", Map.of("player", args[0]));
            return;
        }
        if (isBlockedByExemption(sender, target)) {
            send(sender, "<prefix><#FB7185><player> is protected by moderation exemption.",
                    Map.of("player", target.name()));
            return;
        }
        String reason = joinFrom(args, 1, "Warned by staff");
        Instant now = Instant.now();
        PunishmentRecord record = new PunishmentRecord(
                UUID.randomUUID().toString(),
                PunishmentRecord.Type.WARN,
                target.uuid(),
                target.name(),
                actorId(sender),
                sender.getName(),
                reason,
                now,
                null,
                true,
                null,
                null
        );
        if (!firePunishment(record)) {
            send(sender, "<prefix><#FB7185>The punishment event was cancelled.");
            return;
        }
        punishmentStore.add(record);
        savePunishments();
        audit(sender, "warn", target.name(), "reason=" + reason);
        send(sender, "<prefix><#5CE65C>Warned <#E5E7EB><player><#5CE65C>: <#E5E7EB><reason>",
                Map.of("player", target.name(), "reason", reason));
        if (target.online() != null) {
            target.online().sendMessage(ctx.messages().parse(
                    "<#FBBF24><bold>You have been warned</bold>\n<#9CA3AF>Reason: <#E5E7EB><reason>",
                    Map.of("reason", reason)));
        }
    }

    private void handleHistory(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/history <player>");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            send(sender, "<prefix><#FB7185>No history found for <#E5E7EB><player>.",
                    Map.of("player", args[0]));
            return;
        }
        List<PunishmentRecord> history = punishmentStore.history(target.uuid());
        if (history.isEmpty()) {
            send(sender, "<prefix><#9CA3AF>No punishment history for <#E5E7EB><player><#9CA3AF>.",
                    Map.of("player", target.name()));
            return;
        }
        Instant now = Instant.now();
        send(sender, "<prefix><#5CE65C>Punishment history for <#E5E7EB><player> <#9CA3AF>(<count>):",
                Map.of("player", target.name(), "count", String.valueOf(history.size())));
        int shown = 0;
        for (PunishmentRecord record : history) {
            if (shown >= 25) {
                break;
            }
            shown++;
            send(sender,
                    "<#9CA3AF>• <#E5E7EB><type> <#9CA3AF>| <#5CE65C><status> <#9CA3AF>| by <#E5E7EB><actor> <#9CA3AF>| <#E5E7EB><issued> <#9CA3AF>| <#E5E7EB><reason>",
                    Map.of(
                            "type", record.type().name(),
                            "status", statusOf(record, now),
                            "actor", record.actorName(),
                            "issued", TIME_FORMAT.format(record.issuedAt()),
                            "reason", record.reason()
                    ));
        }
    }

    private static String statusOf(PunishmentRecord record, Instant now) {
        if (record.isCurrentlyActive(now)) {
            if (record.expiresAt() == null) {
                return "active";
            }
            Duration remaining = Duration.between(now, record.expiresAt());
            return "active(" + DurationParser.format(remaining) + ")";
        }
        if (record.revokedAt() != null) {
            return "revoked";
        }
        if (record.expiresAt() != null && !record.expiresAt().isAfter(now)) {
            return "expired";
        }
        return record.active() ? "inactive" : "inactive";
    }

    // ---------------------------------------------------------------------
    // Vanish / Freeze / Inspect commands
    // ---------------------------------------------------------------------

    private void handleVanish(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "<prefix><#FB7185>This command can only be executed by a player.");
            return;
        }
        toggleVanish(player);
    }

    private void toggleVanishFromMenu(Player player) {
        toggleVanish(player);
    }

    private void toggleVanish(Player player) {
        boolean next = !vanished.contains(player.getUniqueId());
        setVanished(player, next);
        audit(player, "vanish", player.getName(), next ? "enabled" : "disabled");
        send(player, next
                ? "<prefix><#5CE65C>Vanish enabled. You are now hidden from non-staff players."
                : "<prefix><#FB7185>Vanish disabled. You are visible again.");
    }

    private void setVanished(Player player, boolean vanish) {
        UUID id = player.getUniqueId();
        if (vanish) {
            vanished.add(id);
            if (Bukkit.getServer() == null) {
                return;
            }
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (viewer.getUniqueId().equals(id)) {
                    continue;
                }
                if (!ctx.permissions().has(viewer, VANISH_SEE)) {
                    ctx.scheduler().runEntity(viewer, () -> {
                        if (viewer.isOnline() && player.isOnline() && vanished.contains(id)) {
                            viewer.hidePlayer(ctx.plugin(), player);
                        }
                    });
                }
            }
        } else {
            vanished.remove(id);
            if (Bukkit.getServer() == null) {
                return;
            }
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                ctx.scheduler().runEntity(viewer, () -> {
                    if (viewer.isOnline() && player.isOnline()) {
                        viewer.showPlayer(ctx.plugin(), player);
                    }
                });
            }
        }
    }

    private void restoreAllVanished() {
        if (ctx == null || Bukkit.getServer() == null || vanished.isEmpty()) {
            vanished.clear();
            return;
        }
        List<UUID> ids = new ArrayList<>(vanished);
        vanished.clear();
        for (UUID id : ids) {
            Player target = Bukkit.getPlayer(id);
            if (target == null) {
                continue;
            }
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                ctx.scheduler().runEntity(viewer, () -> {
                    if (viewer.isOnline() && target.isOnline()) {
                        viewer.showPlayer(ctx.plugin(), target);
                    }
                });
            }
        }
    }

    private void handleFreeze(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/freeze <player>");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null || target.online() == null) {
            send(sender, "<prefix><#FB7185><player> is not online.", Map.of("player", args[0]));
            return;
        }
        Player online = target.online();
        boolean nowFrozen = !frozen.contains(online.getUniqueId());
        if (nowFrozen) {
            frozen.add(online.getUniqueId());
        } else {
            frozen.remove(online.getUniqueId());
        }
        audit(sender, nowFrozen ? "freeze" : "unfreeze", online.getName(), nowFrozen ? "frozen" : "unfrozen");
        send(sender, nowFrozen
                ? "<prefix><#5CE65C>Froze <#E5E7EB><player><#5CE65C>."
                : "<prefix><#5CE65C>Unfroze <#E5E7EB><player><#5CE65C>.",
                Map.of("player", online.getName()));
        online.sendMessage(ctx.messages().parse(nowFrozen
                ? "<#FB7185><bold>You have been frozen</bold>\n<#9CA3AF>Do not move or disconnect; staff will be alerted."
                : "<#5CE65C><bold>You have been unfrozen.</bold>"));
    }

    private void handleInspect(CommandSender sender, String[] args, boolean ender) {
        if (!(sender instanceof Player viewer)) {
            send(sender, "<prefix><#FB7185>This command can only be executed by a player.");
            return;
        }
        if (args.length < 1) {
            send(sender, ender
                    ? "<prefix><#FB7185>Usage: <#E5E7EB>/endersee <player>"
                    : "<prefix><#FB7185>Usage: <#E5E7EB>/invsee <player>");
            return;
        }
        Target target = resolveTarget(args[0]);
        if (target == null) {
            UUID stored = findStoredPlayerByName(args[0]);
            if (stored != null) {
                target = new Target(stored, args[0], null);
            }
        }
        if (target == null) {
            send(sender, "<prefix><#FB7185>Unknown player: <#E5E7EB><player>", Map.of("player", args[0]));
            return;
        }
        String exemptPerm = ender ? ENDERSEE_EXEMPT : INVSEE_EXEMPT;
        String exemptBypass = ender ? ENDERSEE_EXEMPT + ".bypass" : INVSEE_EXEMPT + ".bypass";
        if (target.online() != null
                && target.online().hasPermission(exemptPerm)
                && !ctx.permissions().hasExplicitBypass(viewer, exemptBypass, config.allowOpBypass())) {
            send(sender, "<prefix><#FB7185><player> is protected from inspection.",
                    Map.of("player", target.name()));
            return;
        }
        int limit = ender ? 27 : 41;
        boolean online = target.online() != null && target.online().isOnline();
        ItemStack[] items;
        if (online) {
            items = ender
                    ? target.online().getEnderChest().getContents()
                    : target.online().getInventory().getContents();
        } else {
            items = null;
            if (ctx.playerData() != null) {
                YamlConfiguration yaml = ctx.playerData().getOrLoad(target.uuid());
                items = readMirror(yaml, ender, limit);
            }
            if (items == null) {
                send(sender, "<prefix><#FB7185>No saved inventory snapshot exists for <#E5E7EB><player><#FB7185>.",
                        Map.of("player", target.name()));
                return;
            }
        }
        String viewPermission = ender ? ENDERSEE_VIEW : INVSEE_VIEW;
        String editPermission = ender ? ENDERSEE_EDIT : INVSEE_EDIT;
        UUID targetUuid = target.uuid();
        String targetName = target.name();
        InspectMenu menu = new InspectMenu(
                ctx.messages(),
                ctx.permissions(),
                viewPermission,
                editPermission,
                viewer.getUniqueId(),
                targetUuid,
                targetName,
                ender,
                online,
                items,
                (m, inv) -> syncInspectInventory(viewer, m, inv)
        );
        ctx.gui().open(viewer, menu);
        audit(viewer, (ender ? "endersee" : "invsee") + "-open", targetName,
                "mode=" + (online ? "live" : "offline-snapshot"));
    }

    private void syncInspectInventory(Player viewer, InspectMenu menu, Inventory inventory) {
        if (!enabled || ctx == null || viewer == null || inventory == null) {
            return;
        }
        if (!menu.online() || !viewer.isOnline()) {
            return;
        }
        if (!ctx.permissions().has(viewer, menu.editPermission())) {
            return;
        }
        Player target = Bukkit.getPlayer(menu.targetId());
        if (target == null || !target.isOnline()) {
            ctx.scheduler().runEntity(viewer, viewer::closeInventory);
            return;
        }
        ItemStack[] current = extractItems(menu, inventory);
        if (sameItems(current, menu.copySnapshot())) {
            return;
        }
        ctx.scheduler().runEntity(target, () -> {
            if (!enabled || !target.isOnline()) {
                ctx.scheduler().runEntity(viewer, viewer::closeInventory);
                return;
            }
            ItemStack[] previous = menu.copySnapshot();
            if (sameItems(current, previous)) {
                return;
            }
            // Delta-only slot application so concurrent changes by the target in untouched slots are never clobbered
            int changed = applyDeltaItems(target, menu, previous, current);
            menu.updateSnapshot(current);
            audit(viewer, menu.ender() ? "endersee-edit" : "invsee-edit", menu.targetName(),
                    "changed-slots=" + changed);
        });
    }

    private static int applyDeltaItems(Player target, InspectMenu menu, ItemStack[] previous, ItemStack[] current) {
        int limit = Math.min(menu.itemSlots(), Math.min(previous.length, current.length));
        int changed = 0;
        if (menu.ender()) {
            Inventory ec = target.getEnderChest();
            for (int i = 0; i < Math.min(limit, ec.getSize()); i++) {
                if (!java.util.Objects.equals(previous[i], current[i])) {
                    ec.setItem(i, InspectMenu.cloneOrNull(current[i]));
                    changed++;
                }
            }
        } else {
            org.bukkit.inventory.PlayerInventory inv = target.getInventory();
            for (int i = 0; i < Math.min(limit, 36); i++) {
                if (!java.util.Objects.equals(previous[i], current[i])) {
                    inv.setItem(i, InspectMenu.cloneOrNull(current[i]));
                    changed++;
                }
            }
            if (limit > 36 && !java.util.Objects.equals(previous[36], current[36])) { inv.setHelmet(InspectMenu.cloneOrNull(current[36])); changed++; }
            if (limit > 37 && !java.util.Objects.equals(previous[37], current[37])) { inv.setChestplate(InspectMenu.cloneOrNull(current[37])); changed++; }
            if (limit > 38 && !java.util.Objects.equals(previous[38], current[38])) { inv.setLeggings(InspectMenu.cloneOrNull(current[38])); changed++; }
            if (limit > 39 && !java.util.Objects.equals(previous[39], current[39])) { inv.setBoots(InspectMenu.cloneOrNull(current[39])); changed++; }
            if (limit > 40 && !java.util.Objects.equals(previous[40], current[40])) { inv.setItemInOffHand(InspectMenu.cloneOrNull(current[40])); changed++; }
        }
        return changed;
    }

    private static ItemStack[] extractItems(InspectMenu menu, Inventory inventory) {
        int limit = menu.itemSlots();
        ItemStack[] result = new ItemStack[limit];
        for (int i = 0; i < limit; i++) {
            result[i] = InspectMenu.cloneOrNull(inventory.getItem(i));
        }
        return result;
    }

    private static void applyItems(Player target, InspectMenu menu, ItemStack[] items) {
        if (menu.ender()) {
            Inventory ender = target.getEnderChest();
            for (int i = 0; i < 27; i++) {
                ender.setItem(i, i < items.length ? InspectMenu.cloneOrNull(items[i]) : null);
            }
        } else {
            PlayerInventory inventory = target.getInventory();
            int limit = Math.min(41, inventory.getSize());
            for (int i = 0; i < limit; i++) {
                inventory.setItem(i, i < items.length ? InspectMenu.cloneOrNull(items[i]) : null);
            }
        }
    }

    private static boolean sameItems(ItemStack[] first, ItemStack[] second) {
        int length = Math.max(first == null ? 0 : first.length, second == null ? 0 : second.length);
        for (int i = 0; i < length; i++) {
            ItemStack a = first != null && i < first.length ? first[i] : null;
            ItemStack b = second != null && i < second.length ? second[i] : null;
            if (a == null && b == null) {
                continue;
            }
            if (a == null || b == null) {
                return false;
            }
            if (!a.isSimilar(b) || a.getAmount() != b.getAmount()) {
                return false;
            }
        }
        return true;
    }

    private static int countChanged(ItemStack[] first, ItemStack[] second) {
        int changed = 0;
        int length = Math.max(first == null ? 0 : first.length, second == null ? 0 : second.length);
        for (int i = 0; i < length; i++) {
            ItemStack a = first != null && i < first.length ? first[i] : null;
            ItemStack b = second != null && i < second.length ? second[i] : null;
            if (a == null && b == null) {
                continue;
            }
            if (a == null || b == null || !a.isSimilar(b) || a.getAmount() != b.getAmount()) {
                changed++;
            }
        }
        return changed;
    }

    private static ItemStack[] readMirror(YamlConfiguration yaml, boolean ender, int limit) {
        if (yaml == null) {
            return null;
        }
        String path = "inventory-mirror." + (ender ? "ender" : "main");
        if (!yaml.contains(path)) {
            return null;
        }
        List<?> raw = yaml.getList(path);
        ItemStack[] items = new ItemStack[limit];
        if (raw != null) {
            for (int i = 0; i < limit && i < raw.size(); i++) {
                ItemStack decoded = decodeMirrorItem(raw.get(i));
                if (decoded != null && !decoded.getType().isAir()) {
                    items[i] = decoded;
                }
            }
        }
        return items;
    }

    private static ItemStack decodeMirrorItem(Object element) {
        if (element instanceof ItemStack stack) {
            return stack.clone();
        }
        if (element instanceof java.util.Map<?, ?> rawMap) {
            java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (entry.getKey() != null) {
                    map.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            try {
                Object decoded = org.bukkit.configuration.serialization.ConfigurationSerialization
                        .deserializeObject(map);
                if (decoded instanceof ItemStack stack) {
                    return stack.clone();
                }
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private void writeInventoryMirror(Player player) {
        if (!config.saveMirrorOnQuit() || ctx == null || ctx.playerData() == null) {
            return;
        }
        List<ItemStack> main = snapshotList(player.getInventory().getContents(), 41);
        List<ItemStack> ender = snapshotList(player.getEnderChest().getContents(), 27);
        String name = player.getName();
        ctx.playerData().updateAndSave(player.getUniqueId(), yaml -> {
            yaml.set("last-known-name", name);
            yaml.set("inventory-mirror.main", main);
            yaml.set("inventory-mirror.ender", ender);
            yaml.set("inventory-mirror.updated-at", Instant.now().toString());
        });
    }

    private static List<ItemStack> snapshotList(ItemStack[] contents, int limit) {
        List<ItemStack> list = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            ItemStack item = contents != null && i < contents.length ? contents[i] : null;
            list.add(InspectMenu.cloneOrNull(item));
        }
        return list;
    }

    private void closeInspectMenus() {
        if (ctx == null || Bukkit.getServer() == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            ctx.scheduler().runEntity(player, () -> {
                if (player.getOpenInventory().getTopInventory().getHolder() instanceof MelonMenuHolder holder
                        && holder.menu() instanceof InspectMenu) {
                    player.closeInventory();
                }
            });
        }
    }

    // ---------------------------------------------------------------------
    // Staff tools commands
    // ---------------------------------------------------------------------

    private void handleStaffChat(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/staffchat <message>");
                return;
            }
            toggleStaffChat(player, sender);
            return;
        }
        broadcastStaffChat(sender, String.join(" ", args));
    }

    private void toggleStaffChat(Player player, CommandSender sender) {
        UUID id = player.getUniqueId();
        boolean enabledNow;
        if (staffChatToggled.contains(id)) {
            staffChatToggled.remove(id);
            enabledNow = false;
        } else {
            staffChatToggled.add(id);
            enabledNow = true;
        }
        audit(sender, "staffchat-toggle", player.getName(), enabledNow ? "enabled" : "disabled");
        send(player, enabledNow
                ? "<prefix><#5CE65C>Staff chat toggled <#E5E7EB>on<#5CE65C>. Your messages now go to staff."
                : "<prefix><#FB7185>Staff chat toggled <#E5E7EB>off<#FB7185>.");
    }

    private void broadcastStaffChat(CommandSender sender, String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        Component formatted = ctx.messages().parse(
                "<#FBBF24><bold>[Staff]</bold> <#9CA3AF><sender> <#9CA3AF>» <#E5E7EB><message>",
                Map.of("sender", sender.getName(), "message", message));
        if (Bukkit.getServer() != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (ctx.permissions().has(online, STAFF_CHAT_PERMISSION)) {
                    ctx.scheduler().runEntity(online, () -> online.sendMessage(formatted));
                }
            }
        } else {
            sender.sendMessage(formatted);
        }
        audit(sender, "staffchat", "staff", message);
    }

    private void handleBroadcast(CommandSender sender, String[] args) {
        if (args.length < 1) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/broadcast [chat|title|actionbar] <message>");
            return;
        }
        String mode = config.defaultBroadcastMode();
        int start = 0;
        if (args.length >= 2) {
            String first = args[0].toLowerCase(Locale.ROOT);
            if (first.equals("chat") || first.equals("title") || first.equals("actionbar")) {
                mode = first;
                start = 1;
            }
        }
        String message = String.join(" ", Arrays.copyOfRange(args, start, args.length)).trim();
        if (message.isEmpty()) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/broadcast [chat|title|actionbar] <message>");
            return;
        }
        Map<String, String> placeholders = Map.of("message", message);
        Component chatLine = ctx.messages().parse(
                "<#5CE65C><bold>[Broadcast]</bold> <#E5E7EB><message>", placeholders);
        Component actionLine = ctx.messages().parse("<#5CE65C><message>", placeholders);
        Component titleMain = ctx.messages().parse("<#5CE65C><bold><message>", placeholders);
        Title.Times times = Title.Times.times(
                Duration.ofMillis(config.titleFadeInTicks() * 50L),
                Duration.ofMillis(config.titleStayTicks() * 50L),
                Duration.ofMillis(config.titleFadeOutTicks() * 50L));
        Title title = Title.title(titleMain, Component.empty(), times);

        final String broadcastMode = mode;
        if (Bukkit.getServer() != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                ctx.scheduler().runEntity(online,
                        () -> deliverBroadcast(online, broadcastMode, chatLine, actionLine, title));
            }
        }
        audit(sender, "broadcast", "server", "mode=" + broadcastMode + " message=" + message);
        send(sender, "<prefix><#5CE65C>Broadcast sent (<#9CA3AF><mode><#5CE65C>): <#E5E7EB><message>",
                Map.of("mode", mode, "message", message));
    }

    private static void deliverBroadcast(Player player, String mode, Component chat, Component action, Title title) {
        switch (mode) {
            case "title" -> player.showTitle(title);
            case "actionbar" -> player.sendActionBar(action);
            default -> player.sendMessage(chat);
        }
    }

    private void handleMaintenance(CommandSender sender, String[] args) {
        if (args.length == 0) {
            send(sender, "<prefix><#5CE65C>Maintenance mode is currently <#E5E7EB><state><#5CE65C>.",
                    Map.of("state", maintenanceEnabled ? "ON" : "OFF"));
            return;
        }
        String arg = args[0].toLowerCase(Locale.ROOT);
        Boolean next = switch (arg) {
            case "on", "enable", "true" -> Boolean.TRUE;
            case "off", "disable", "false" -> Boolean.FALSE;
            default -> null;
        };
        if (next == null) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon maintenance <on|off>");
            return;
        }
        setMaintenance(sender, next);
    }

    private void setMaintenance(CommandSender sender, boolean next) {
        if (ctx.configManager() != null) {
            ValidationResult result = ctx.configManager().updateModuleSetting(id(), "maintenance.enabled", next);
            if (!result.isValid()) {
                send(sender, "<prefix><#FB7185>Could not update maintenance mode: <#E5E7EB><error>",
                        Map.of("error", String.join("; ", result.errors())));
                return;
            }
        }
        this.maintenanceEnabled = next;
        audit(sender, "maintenance", "server", next ? "enabled" : "disabled");
        send(sender, next
                ? "<prefix><#FB7185>Maintenance mode enabled. Non-bypass logins are now blocked."
                : "<prefix><#5CE65C>Maintenance mode disabled.");
    }

    private void handleWhitelist(CommandSender sender, String[] args) {
        if (args.length == 0) {
            send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/whitelistplus <add|remove|list|on|off> [player]");
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> {
                List<WhitelistPlusStore.Entry> entries = whitelistStore.snapshot();
                send(sender, "<prefix><#5CE65C>Whitelist+ is <#E5E7EB><state><#5CE65C> (<count> entries):",
                        Map.of("state", whitelistEnabled ? "ON" : "OFF", "count", String.valueOf(entries.size())));
                for (WhitelistPlusStore.Entry entry : entries) {
                    send(sender, "<#9CA3AF>• <#E5E7EB><name> <#9CA3AF>(<uuid>)",
                            Map.of("name", entry.name().isBlank() ? entry.uuid().toString() : entry.name(),
                                    "uuid", entry.uuid().toString()));
                }
            }
            case "on", "off" -> {
                boolean next = sub.equals("on");
                if (ctx.configManager() != null) {
                    ValidationResult result = ctx.configManager().updateModuleSetting(id(), "whitelist-plus.enabled", next);
                    if (!result.isValid()) {
                        send(sender, "<prefix><#FB7185>Could not update Whitelist+: <#E5E7EB><error>",
                                Map.of("error", String.join("; ", result.errors())));
                        return;
                    }
                }
                this.whitelistEnabled = next;
                audit(sender, "whitelist-toggle", "server", next ? "enabled" : "disabled");
                send(sender, next
                        ? "<prefix><#5CE65C>Whitelist+ enabled."
                        : "<prefix><#FB7185>Whitelist+ disabled.");
            }
            case "add" -> {
                if (args.length < 2) {
                    send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/whitelistplus add <player>");
                    return;
                }
                ResolvedIdentity identity = resolveIdentity(args[1], args.length > 2 ? args[2] : null);
                if (identity == null) {
                    send(sender, "<prefix><#FB7185>Unknown player or UUID: <#E5E7EB><input>",
                            Map.of("input", args[1]));
                    return;
                }
                whitelistStore.add(identity.uuid(), identity.name());
                saveWhitelist();
                audit(sender, "whitelist-add", identity.name(), identity.uuid().toString());
                send(sender, "<prefix><#5CE65C>Added <#E5E7EB><name><#5CE65C> to Whitelist+.",
                        Map.of("name", identity.name().isBlank() ? identity.uuid().toString() : identity.name()));
            }
            case "remove" -> {
                if (args.length < 2) {
                    send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/whitelistplus remove <player>");
                    return;
                }
                Optional<WhitelistPlusStore.Entry> removed = Optional.empty();
                UUID uuid = parseUuid(args[1]);
                if (uuid != null) {
                    removed = whitelistStore.remove(uuid);
                }
                if (removed.isEmpty()) {
                    ResolvedIdentity identity = resolveIdentity(args[1], null);
                    if (identity != null) {
                        removed = whitelistStore.remove(identity.uuid());
                    }
                }
                if (removed.isEmpty()) {
                    removed = whitelistStore.removeByName(args[1]);
                }
                if (removed.isEmpty()) {
                    send(sender, "<prefix><#FB7185><input> is not on Whitelist+.",
                            Map.of("input", args[1]));
                    return;
                }
                saveWhitelist();
                WhitelistPlusStore.Entry entry = removed.get();
                String label = entry.name().isBlank() ? entry.uuid().toString() : entry.name();
                audit(sender, "whitelist-remove", label, entry.uuid().toString());
                send(sender, "<prefix><#5CE65C>Removed <#E5E7EB><name><#5CE65C> from Whitelist+.",
                        Map.of("name", label));
            }
            default -> send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/whitelistplus <add|remove|list|on|off> [player]");
        }
    }

    private record ResolvedIdentity(UUID uuid, String name) {}

    private ResolvedIdentity resolveIdentity(String input, String fallbackName) {
        UUID parsed = parseUuid(input);
        if (parsed != null) {
            String name = fallbackName == null ? "" : fallbackName;
            if (Bukkit.getServer() != null) {
                Player online = Bukkit.getPlayer(parsed);
                if (online != null) {
                    name = online.getName();
                }
            }
            return new ResolvedIdentity(parsed, name);
        }
        Target target = resolveTarget(input);
        if (target != null) {
            return new ResolvedIdentity(target.uuid(), target.name());
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Event listeners
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        UUID uuid = event.getUniqueId();
        Optional<PunishmentRecord> ban = punishmentStore.activeBan(uuid, Instant.now());
        if (ban.isPresent()) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, banScreen(ban.get()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(PlayerLoginEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        Player player = event.getPlayer();
        if (maintenanceEnabled
                && !ctx.permissions().hasExplicitBypass(player, MAINTENANCE_BYPASS, false)) {
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER,
                    ctx.messages().parse(config.maintenanceKickMessage()));
            return;
        }
        if (whitelistEnabled
                && !whitelistStore.isEmpty()
                && !whitelistStore.contains(player.getUniqueId())
                && !ctx.permissions().hasExplicitBypass(player, WHITELIST_BYPASS, false)) {
            event.disallow(PlayerLoginEvent.Result.KICK_WHITELIST,
                    ctx.messages().parse(config.whitelistKickMessage()));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        Player joiner = event.getPlayer();
        if (vanished.contains(joiner.getUniqueId()) && !ctx.permissions().has(joiner, VANISH_SEE)) {
            event.joinMessage(null);
        }
        if (vanished.isEmpty() || Bukkit.getServer() == null) {
            return;
        }
        if (!ctx.permissions().has(joiner, VANISH_SEE)) {
            for (UUID id : vanished) {
                Player hidden = Bukkit.getPlayer(id);
                if (hidden != null && !hidden.getUniqueId().equals(joiner.getUniqueId())) {
                    ctx.scheduler().runEntity(joiner, () -> {
                        if (joiner.isOnline() && hidden.isOnline() && vanished.contains(id)) {
                            joiner.hidePlayer(ctx.plugin(), hidden);
                        }
                    });
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (vanished.remove(id)) {
            event.quitMessage(null);
        }
        staffChatToggled.remove(id);
        chatFilter.clear(id);
        if (frozen.remove(id)) {
            alertFrozenLogout(player);
        }
        writeInventoryMirror(player);
    }

    private void alertFrozenLogout(Player player) {
        audit(player, "freeze-logout", player.getName(), "logged out while frozen");
        if (Bukkit.getServer() == null) {
            return;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getUniqueId().equals(player.getUniqueId())) {
                continue;
            }
            if (ctx.permissions().has(online, "meloncore.mod.freeze")) {
                Component alert = ctx.messages().parse(
                        "<prefix><#FB7185><bold>Frozen player logged out:</bold> <#E5E7EB><player>",
                        Map.of("player", player.getName()));
                ctx.scheduler().runEntity(online, () -> online.sendMessage(alert));
            }
        }
        ctx.logger().warning("[MelonCore/Moderation] Frozen player " + player.getName() + " logged out.");
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (enabled && vanished.contains(event.getPlayer().getUniqueId())) {
            event.message(null);
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (enabled && event.getEntity() instanceof Player player && vanished.contains(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!enabled || !frozen.contains(event.getPlayer().getUniqueId())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) {
            return;
        }
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            event.setTo(from);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (enabled && event.getEntity() instanceof Player player && frozen.contains(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (enabled && event.getDamager() instanceof Player player && frozen.contains(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (enabled && frozen.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (enabled && frozen.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (enabled && frozen.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (enabled && frozen.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        Player player = event.getPlayer();
        if (frozen.contains(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (!vanished.contains(player.getUniqueId()) || !config.vanishContainerPreview()) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || player.isSneaking()) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !isPreviewContainer(block.getType())) {
            return;
        }
        BlockState state = block.getState();
        Inventory snapshotInventory = null;
        if (state instanceof TileStateInventoryHolder tile) {
            snapshotInventory = tile.getSnapshotInventory();
        } else if (state instanceof BlockInventoryHolder holder) {
            snapshotInventory = holder.getInventory();
        }
        if (snapshotInventory == null) {
            return;
        }
        event.setCancelled(true);
        ItemStack[] contents = snapshotInventory.getContents();
        ItemStack[] cloned = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            cloned[i] = InspectMenu.cloneOrNull(contents[i]);
        }
        Component title = ctx.messages().parse("<#1B1F24>Preview: <#5CE65C><block>",
                Map.of("block", prettyMaterial(block.getType())));
        ctx.gui().open(player, new ContainerPreviewMenu(title, cloned));
    }

    private static boolean isPreviewContainer(Material material) {
        return material == Material.CHEST
                || material == Material.TRAPPED_CHEST
                || material == Material.BARREL
                || Tag.SHULKER_BOXES.isTagged(material);
    }

    private static String prettyMaterial(Material material) {
        String raw = material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        StringBuilder out = new StringBuilder(raw.length());
        boolean upper = true;
        for (char c : raw.toCharArray()) {
            if (c == ' ') {
                out.append(' ');
                upper = true;
            } else if (upper) {
                out.append(Character.toUpperCase(c));
                upper = false;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    @EventHandler
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        Player player = event.getPlayer();
        if (frozen.contains(player.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage(ctx.messages().parse("<#FB7185>You cannot use commands while frozen."));
            return;
        }
        if (!config.commandBlockerEnabled()) {
            return;
        }
        if (ctx.permissions().hasExplicitBypass(player, CMD_BLOCKER_BYPASS, config.allowOpBypass())) {
            return;
        }
        if (CommandBlocker.isBlocked(config.blockedCommands(), event.getMessage())) {
            event.setCancelled(true);
            player.sendMessage(ctx.messages().parse("<#FB7185>That command is blocked on this server."));
        }
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        if (!enabled || ctx == null) {
            return;
        }
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Optional<PunishmentRecord> mute = punishmentStore.activeMute(id, Instant.now());
        if (mute.isPresent()) {
            event.setCancelled(true);
            Component notice = muteScreen(mute.get());
            ctx.scheduler().runEntity(player, () -> player.sendMessage(notice));
            return;
        }
        String plain = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (staffChatToggled.contains(id)) {
            event.setCancelled(true);
            Player senderRef = player;
            ctx.scheduler().runGlobal(() -> broadcastStaffChat(senderRef, plain));
            return;
        }
        if (!config.chatFilterEnabled()) {
            return;
        }
        if (ctx.permissions().hasExplicitBypass(player, CHAT_FILTER_BYPASS, config.allowOpBypass())) {
            return;
        }
        Optional<String> blocked = chatFilter.findBlockedWord(plain);
        if (blocked.isPresent()) {
            event.setCancelled(true);
            Component notice = ctx.messages().parse("<#FB7185>Your message contains a blocked word.");
            ctx.scheduler().runEntity(player, () -> player.sendMessage(notice));
            return;
        }
        if (chatFilter.cooldownMillis() > 0L) {
            long remaining = chatFilter.checkAndRecord(id, System.currentTimeMillis());
            if (remaining > 0L) {
                event.setCancelled(true);
                long seconds = Math.max(1L, (remaining + 999L) / 1000L);
                Component notice = ctx.messages().parse(
                        "<#FBBF24>Please slow down. Wait <#5CE65C><seconds>s <#FBBF24>before chatting again.",
                        Map.of("seconds", String.valueOf(seconds)));
                ctx.scheduler().runEntity(player, () -> player.sendMessage(notice));
            }
        }
    }

    @EventHandler
    public void onServerPing(PaperServerListPingEvent event) {
        if (!enabled || vanished.isEmpty()) {
            return;
        }
        int onlineVanished = 0;
        if (Bukkit.getServer() != null) {
            for (UUID id : vanished) {
                if (Bukkit.getPlayer(id) != null) {
                    onlineVanished++;
                }
            }
        }
        try {
            var listed = event.getListedPlayers();
            if (listed != null) {
                listed.removeIf(info -> vanished.contains(info.id()));
            }
        } catch (RuntimeException ignored) {
            // Best-effort: hide player sample when the implementation allows it
        }
        try {
            var listed = event.getListedPlayers();
            if (listed != null) {
                listed.removeIf(info -> vanished.contains(info.id()));
            }
        } catch (RuntimeException ignored) {
            // Best-effort: hide player sample when the implementation allows it
        }
        if (onlineVanished > 0) {
            event.setNumPlayers(Math.max(0, event.getNumPlayers() - onlineVanished));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInspectClick(InventoryClickEvent event) {
        if (!enabled || ctx == null || !(event.getWhoClicked() instanceof Player viewer)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof MelonMenuHolder holder
                && holder.menu() instanceof InspectMenu menu
                && menu.online()) {
            ctx.scheduler().runEntityDelayed(viewer, () -> syncInspectInventory(viewer, menu, top), null, 1L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInspectDrag(InventoryDragEvent event) {
        if (!enabled || ctx == null || !(event.getWhoClicked() instanceof Player viewer)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof MelonMenuHolder holder
                && holder.menu() instanceof InspectMenu menu
                && menu.online()) {
            ctx.scheduler().runEntityDelayed(viewer, () -> syncInspectInventory(viewer, menu, top), null, 1L);
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private void expirePunishments() {
        if (!enabled || punishmentStore == null) {
            return;
        }
        if (punishmentStore.expireInactive(Instant.now())) {
            savePunishments();
        }
    }

    boolean canPunish(CommandSender sender, UUID targetId, Player onlineTarget) {
        if (sender instanceof ConsoleCommandSender) {
            return true;
        }
        Target target = new Target(targetId, onlineTarget == null ? String.valueOf(targetId) : onlineTarget.getName(),
                onlineTarget);
        return !isBlockedByExemption(sender, target);
    }

    private boolean isBlockedByExemption(CommandSender sender, Target target) {
        if (sender instanceof ConsoleCommandSender) {
            return false;
        }
        if (target == null || target.online() == null) {
            return false;
        }
        if (!target.online().hasPermission(EXEMPT_PERMISSION)) {
            return false;
        }
        return !ctx.permissions().hasExplicitBypass(sender, EXEMPT_BYPASS_PERMISSION, config.allowOpBypass());
    }

    private Target resolveTarget(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        if (Bukkit.getServer() != null) {
            Player online = Bukkit.getPlayerExact(name);
            if (online != null) {
                return new Target(online.getUniqueId(), online.getName(), online);
            }
            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
            if (cached != null) {
                String resolvedName = cached.getName() == null ? name : cached.getName();
                return new Target(cached.getUniqueId(), resolvedName, null);
            }
        }
        Optional<UUID> known = punishmentStore.findTargetUuidByName(name);
        if (known.isPresent()) {
            UUID uuid = known.get();
            String resolvedName = punishmentStore.history(uuid).stream()
                    .filter(record -> record.targetName().equalsIgnoreCase(name))
                    .map(PunishmentRecord::targetName)
                    .findFirst()
                    .orElse(name);
            return new Target(uuid, resolvedName, null);
        }
        return null;
    }

    private UUID findStoredPlayerByName(String name) {
        if (name == null || name.isBlank() || ctx == null || ctx.playerData() == null) {
            return null;
        }
        try {
            for (UUID id : ctx.playerData().listStoredPlayers()) {
                YamlConfiguration yaml = ctx.playerData().getOrLoad(id);
                if (name.equalsIgnoreCase(yaml.getString("last-known-name", ""))) {
                    return id;
                }
            }
        } catch (IOException ignored) {
            // Snapshot lookup is best effort
        }
        return null;
    }

    private void savePunishments() {
        if (ctx == null || punishmentsPath == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        punishmentStore.writeTo(yaml);
        ctx.storage().saveAsync(punishmentsPath, yaml);
    }

    private void saveWhitelist() {
        if (ctx == null || whitelistPath == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        whitelistStore.writeTo(yaml);
        ctx.storage().saveAsync(whitelistPath, yaml);
    }

    private boolean firePunishment(PunishmentRecord record) {
        if (ctx == null || ctx.plugin() == null || Bukkit.getServer() == null) {
            return true;
        }
        MelonPunishmentEvent event = new MelonPunishmentEvent(record);
        Bukkit.getPluginManager().callEvent(event);
        return !event.isCancelled();
    }

    private Component banScreen(PunishmentRecord record) {
        String expiry = record.expiresAt() == null ? "Never" : TIME_FORMAT.format(record.expiresAt());
        return ctx.messages().parse(
                "<#FB7185><bold>You are banned from this server</bold>\n<#9CA3AF>Reason: <#E5E7EB><reason>\n<#9CA3AF>Expires: <#E5E7EB><expiry>",
                Map.of("reason", record.reason(), "expiry", expiry));
    }

    private Component muteScreen(PunishmentRecord record) {
        String expiry = record.expiresAt() == null ? "Never" : TIME_FORMAT.format(record.expiresAt())
                + " (" + DurationParser.format(Duration.between(Instant.now(), record.expiresAt())) + " remaining)";
        return ctx.messages().parse(
                "<#FB7185><bold>You are muted</bold>\n<#9CA3AF>Reason: <#E5E7EB><reason>\n<#9CA3AF>Expires: <#E5E7EB><expiry>",
                Map.of("reason", record.reason(), "expiry", expiry));
    }

    private void audit(CommandSender actor, String action, String target, String details) {
        if (ctx == null) {
            return;
        }
        UUID actorId = actor instanceof Player player ? player.getUniqueId() : null;
        ctx.auditLog().record(actorId, actor.getName(), "moderation", action, target, details);
    }

    private void send(CommandSender sender, String miniMessage) {
        send(sender, miniMessage, Map.of());
    }

    private void send(CommandSender sender, String miniMessage, Map<String, String> placeholders) {
        if (sender == null) {
            return;
        }
        if (ctx != null && ctx.messages() != null) {
            ctx.messages().sendRaw(sender, miniMessage, placeholders);
        }
    }

    private static UUID actorId(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId() : null;
    }

    private static String joinFrom(String[] args, int start, String fallback) {
        if (args == null || start >= args.length) {
            return fallback;
        }
        String joined = String.join(" ", Arrays.copyOfRange(args, start, args.length)).trim();
        return joined.isEmpty() ? fallback : joined;
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
