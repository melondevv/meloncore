package dev.melondev.meloncore.modules.teleport;

import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.WarpRecord;
import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.module.ModuleContext;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * Registers every teleport standalone command and {@code /melon <subcommand>} route.
 */
final class TeleportCommands {

    private final TeleportModule module;
    private final List<MelonSubCommand> commands;
    private boolean standaloneRegistered;

    TeleportCommands(TeleportModule module) {
        this.module = module;
        this.commands = List.of(
                command("sethome", "Set a personal home", "/sethome [name]", TeleportModule.PERM_HOME_SET,
                        (player, args) -> module.setHomeFromCommand(
                                player, args.length == 0 ? "home" : args[0]),
                        (sender, args) -> args.length <= 1 ? List.of("home") : List.of()),
                command("home", "Teleport to one of your homes", "/home [name]", TeleportModule.PERM_HOME_USE,
                        (player, args) -> commandHome(player, args),
                        (sender, args) -> args.length <= 1 ? tabHomes(sender) : List.of()),
                command("delhome", "Delete one of your homes", "/delhome <name>", TeleportModule.PERM_HOME_DELETE,
                        (player, args) -> {
                            if (args.length < 1) {
                                usage(player, "/delhome <name>");
                                return;
                            }
                            module.deleteHomeFromCommand(player, args[0]);
                        },
                        (sender, args) -> args.length <= 1 ? tabHomes(sender) : List.of()),
                command("homes", "Open your homes menu", "/homes", TeleportModule.PERM_HOME_USE,
                        (player, args) -> module.openHomes(player), null),
                command("tpa", "Request to teleport to another player", "/tpa <player>", TeleportModule.PERM_TPA_USE,
                        (player, args) -> commandTpa(player, args, TpaRequestRegistry.RequestType.TO_TARGET),
                        (sender, args) -> args.length <= 1 ? tabPlayers(sender) : List.of()),
                command("tpahere", "Ask another player to teleport to you", "/tpahere <player>", TeleportModule.PERM_TPA_USE,
                        (player, args) -> commandTpa(player, args, TpaRequestRegistry.RequestType.HERE),
                        (sender, args) -> args.length <= 1 ? tabPlayers(sender) : List.of()),
                command("tpaccept", "Accept a pending teleport request", "/tpaccept [player]", TeleportModule.PERM_TPA_USE,
                        (player, args) -> module.acceptTpaRequest(player, args.length >= 1 ? args[0] : null),
                        (sender, args) -> args.length <= 1 ? tabIncoming(sender) : List.of()),
                command("tpdeny", "Deny a pending teleport request", "/tpdeny [player]", TeleportModule.PERM_TPA_USE,
                        (player, args) -> module.denyTpaRequest(player, args.length >= 1 ? args[0] : null),
                        (sender, args) -> args.length <= 1 ? tabIncoming(sender) : List.of()),
                command("tpatoggle", "Toggle incoming teleport requests", "/tpatoggle", TeleportModule.PERM_TPA_USE,
                        (player, args) -> module.toggleTpa(player), null),
                command("rtp", "Teleport to a safe random location", "/rtp", TeleportModule.PERM_RTP_USE,
                        (player, args) -> module.startRtp(player), null),
                command("spawn", "Teleport to the server spawn", "/spawn", TeleportModule.PERM_SPAWN,
                        (player, args) -> module.teleportToSpawn(player), null),
                command("setspawn", "Set the server spawn to your location", "/setspawn", TeleportModule.PERM_SPAWN_ADMIN,
                        (player, args) -> module.setSpawnAtPlayer(player), null),
                command("warp", "Teleport to a warp or open the warps menu", "/warp [name]", TeleportModule.PERM_WARP_USE,
                        (player, args) -> commandWarp(player, args),
                        (sender, args) -> args.length <= 1 ? tabWarps(sender) : List.of()),
                command("setwarp", "Create or update a warp", "/setwarp <name> [permission]", TeleportModule.PERM_WARP_ADMIN,
                        (player, args) -> {
                            if (args.length < 1) {
                                usage(player, "/setwarp <name> [permission]");
                                return;
                            }
                            module.setWarpAtPlayer(player, args[0], args.length >= 2 ? args[1] : "");
                        }, null),
                command("delwarp", "Delete an existing warp", "/delwarp <name>", TeleportModule.PERM_WARP_ADMIN,
                        (player, args) -> {
                            if (args.length < 1) {
                                usage(player, "/delwarp <name>");
                                return;
                            }
                            module.deleteWarpFromCommand(player, args[0]);
                        },
                        (sender, args) -> args.length <= 1 ? tabAllWarps() : List.of()),
                command("back", "Return to your previous location", "/back", TeleportModule.PERM_BACK,
                        (player, args) -> module.teleportBack(player), null)
        );
    }

    void register(ModuleContext ctx) {
        if (!standaloneRegistered) {
            for (MelonSubCommand command : commands) {
                ctx.commands().registerStandalone(command);
            }
            standaloneRegistered = true;
        }
        for (MelonSubCommand command : commands) {
            ctx.commands().registerSubCommand(command);
        }
    }

    void unregisterSubcommands(ModuleContext ctx) {
        for (MelonSubCommand command : commands) {
            ctx.commands().unregisterSubCommand(command.name());
        }
    }

    private void commandHome(Player player, String[] args) {
        String raw = args.length == 0 ? "home" : args[0];
        Optional<String> parsed = TeleportNames.parseName(raw);
        if (parsed.isEmpty()) {
            module.sendMessage(player, "<prefix><#FB7185>Invalid home name. Use 1-24 letters, numbers, '_' or '-'.");
            return;
        }
        Optional<HomeRecord> home = module.manager().home(player.getUniqueId(), parsed.get());
        if (home.isEmpty()) {
            module.sendMessage(player,
                    "<prefix><#FB7185>You do not have a home named '<#E5E7EB><name><#FB7185>'. Use /homes to list them.",
                    Map.of("name", parsed.get()));
            return;
        }
        module.teleportToHome(player, home.get());
    }

    private void commandWarp(Player player, String[] args) {
        if (args.length == 0) {
            module.openWarps(player);
            return;
        }
        Optional<String> parsed = TeleportNames.parseName(args[0]);
        if (parsed.isEmpty()) {
            module.sendMessage(player, "<prefix><#FB7185>Invalid warp name.");
            return;
        }
        Optional<WarpRecord> warp = module.manager().warp(parsed.get());
        if (warp.isEmpty()) {
            module.sendMessage(player, "<prefix><#FB7185>Warp '<#E5E7EB><name><#FB7185>' does not exist.",
                    Map.of("name", parsed.get()));
            return;
        }
        module.teleportToWarp(player, warp.get());
    }

    private void commandTpa(Player player, String[] args, TpaRequestRegistry.RequestType type) {
        if (args.length < 1) {
            usage(player, type == TpaRequestRegistry.RequestType.TO_TARGET ? "/tpa <player>" : "/tpahere <player>");
            return;
        }
        Player target = onlinePlayerExact(args[0]);
        if (target == null) {
            module.sendMessage(player, "<prefix><#FB7185>Player '<#E5E7EB><player><#FB7185>' is not online.",
                    Map.of("player", args[0]));
            return;
        }
        module.sendTpaRequest(player, target, type);
    }

    private void usage(Player player, String usage) {
        module.sendMessage(player, "<prefix><#FB7185>Usage: <#E5E7EB><usage>", Map.of("usage", usage));
    }

    private List<String> tabHomes(CommandSender sender) {
        if (!(sender instanceof Player player) || module.manager() == null) {
            return List.of();
        }
        return module.manager().homes(player.getUniqueId()).stream()
                .map(HomeRecord::name)
                .sorted()
                .toList();
    }

    private List<String> tabAllWarps() {
        if (module.manager() == null) {
            return List.of();
        }
        return module.manager().warps().stream()
                .map(WarpRecord::name)
                .sorted()
                .toList();
    }

    private List<String> tabWarps(CommandSender sender) {
        if (module.manager() == null) {
            return List.of();
        }
        return module.manager().warps().stream()
                .filter(warp -> !(sender instanceof Player player) || module.canUseWarp(player, warp))
                .map(WarpRecord::name)
                .sorted()
                .toList();
    }

    private List<String> tabPlayers(CommandSender sender) {
        if (Bukkit.getServer() == null) {
            return List.of();
        }
        String selfName = sender instanceof Player player ? player.getName() : null;
        return Bukkit.getOnlinePlayers().stream()
                .map(Player::getName)
                .filter(name -> !name.equalsIgnoreCase(selfName))
                .sorted()
                .toList();
    }

    private List<String> tabIncoming(CommandSender sender) {
        if (!(sender instanceof Player player) || Bukkit.getServer() == null) {
            return List.of();
        }
        return module.tpaRequests().incoming(player.getUniqueId()).stream()
                .map(TpaRequestRegistry.TeleportRequest::sender)
                .map(TeleportCommands::onlinePlayerName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    private static String onlinePlayerName(UUID playerId) {
        if (playerId == null || Bukkit.getServer() == null) {
            return null;
        }
        Player online = Bukkit.getPlayer(playerId);
        return online == null ? null : online.getName();
    }

    private static Player onlinePlayerExact(String name) {
        if (name == null || name.isBlank() || Bukkit.getServer() == null) {
            return null;
        }
        return Bukkit.getPlayerExact(name);
    }

    private MelonSubCommand command(
            String name,
            String description,
            String usage,
            String permission,
            BiConsumer<Player, String[]> handler,
            BiFunction<CommandSender, String[], List<String>> tab
    ) {
        return new MelonSubCommand() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public String usage() {
                return usage;
            }

            @Override
            public String permission() {
                return permission;
            }

            @Override
            public boolean playerOnly() {
                return true;
            }

            @Override
            public Duration cooldown() {
                return Duration.ZERO;
            }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                if (!module.isEnabled()) {
                    module.sendMessage(sender, "<prefix><#FB7185>The teleport module is currently disabled.");
                    return;
                }
                if (!(sender instanceof Player player)) {
                    module.sendMessage(sender, "<prefix><#FB7185>This command can only be executed by a player.");
                    return;
                }
                if (module.manager() == null) {
                    module.sendMessage(sender, "<prefix><#FB7185>The teleport module is still loading.");
                    return;
                }
                handler.accept(player, args);
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String[] args) {
                if (tab == null || !module.isEnabled()) {
                    return List.of();
                }
                List<String> suggestions = tab.apply(sender, args);
                return suggestions == null ? List.of() : suggestions;
            }
        };
    }
}
