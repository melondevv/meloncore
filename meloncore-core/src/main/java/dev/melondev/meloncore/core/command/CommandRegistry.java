package dev.melondev.meloncore.core.command;

import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Consistent command dispatcher for {@code /melon} ({@code /mc}) plus clean Paper CommandMap
 * registration for module standalone commands (e.g., {@code /home}, {@code /tpa}, {@code /kit}, {@code /vanish}).
 */
public class CommandRegistry implements CommandExecutor, TabCompleter {

    private final JavaPlugin plugin;
    private final PermissionService permissions;
    private final MessageService messages;
    private final CooldownTracker cooldowns;
    private final Map<String, MelonSubCommand> subcommands = new LinkedHashMap<>();
    private final Map<String, MelonSubCommand> aliasIndex = new LinkedHashMap<>();
    private final List<Command> dynamicCommands = new ArrayList<>();
    private volatile Consumer<Player> rootPlayerHandler;

    public CommandRegistry(
            JavaPlugin plugin,
            PermissionService permissions,
            MessageService messages,
            CooldownTracker cooldowns
    ) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.cooldowns = Objects.requireNonNull(cooldowns, "cooldowns");
    }

    public void setRootPlayerHandler(Consumer<Player> rootPlayerHandler) {
        this.rootPlayerHandler = rootPlayerHandler;
    }

    public void bindRootCommand() {
        PluginCommand root = plugin.getCommand("melon");
        if (root != null) {
            root.setExecutor(this);
            root.setTabCompleter(this);
        }
    }

    public void registerSubCommand(MelonSubCommand command) {
        Objects.requireNonNull(command, "command");
        String key = command.name().toLowerCase(Locale.ROOT);
        subcommands.put(key, command);
        aliasIndex.put(key, command);
        for (String alias : command.aliases()) {
            aliasIndex.put(alias.toLowerCase(Locale.ROOT), command);
        }
    }

    public void unregisterSubCommand(String name) {
        MelonSubCommand removed = subcommands.remove(name.toLowerCase(Locale.ROOT));
        if (removed != null) {
            aliasIndex.values().removeIf(c -> c == removed);
        }
    }

    /**
     * Registers a top-level command dynamically via Paper's {@link Bukkit#getCommandMap()}
     * without brittle NMS reflection, honoring permissions, player-only checks, and cooldowns.
     */
    public void registerStandalone(MelonSubCommand command) {
        Objects.requireNonNull(command, "command");
        CommandMap commandMap = Bukkit.getCommandMap();
        Command bukkitCmd = new Command(
                command.name().toLowerCase(Locale.ROOT),
                command.description(),
                command.usage(),
                command.aliases()
        ) {
            @Override
            public boolean execute(@NotNull CommandSender sender, @NotNull String label, @NotNull String[] args) {
                dispatch(command, sender, label, args);
                return true;
            }

            @Override
            public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, @NotNull String[] args) {
                if (!command.permission().isEmpty() && !permissions.has(sender, command.permission())) {
                    return List.of();
                }
                return filterPrefix(command.tabComplete(sender, args), args.length == 0 ? "" : args[args.length - 1]);
            }
        };
        if (!command.permission().isEmpty()) {
            bukkitCmd.setPermission(command.permission());
        }
        commandMap.register("meloncore", bukkitCmd);
        dynamicCommands.add(bukkitCmd);
    }

    public Collection<MelonSubCommand> subcommands() {
        return Collections.unmodifiableCollection(subcommands.values());
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player && rootPlayerHandler != null && permissions.has(player, "meloncore.menu.player")) {
                rootPlayerHandler.accept(player);
                return true;
            }
            sendHelp(sender, label);
            return true;
        }

        String subName = args[0].toLowerCase(Locale.ROOT);
        if ("help".equals(subName) || "?".equals(subName)) {
            sendHelp(sender, label);
            return true;
        }

        MelonSubCommand sub = aliasIndex.get(subName);
        if (sub == null) {
            messages.send(sender, "command.unknown", Map.of("subcommand", args[0], "label", label));
            return true;
        }

        String[] subArgs = Arrays.copyOfRange(args, 1, args.length);
        dispatch(sub, sender, label + " " + args[0], subArgs);
        return true;
    }

    public void dispatch(MelonSubCommand command, CommandSender sender, String label, String[] args) {
        if (command.playerOnly() && !(sender instanceof Player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!command.permission().isEmpty() && !permissions.has(sender, command.permission())) {
            messages.send(sender, "command.no-permission", Map.of("permission", command.permission()));
            return;
        }
        if (sender instanceof Player player && !command.cooldown().isZero()
                && !permissions.hasExplicitBypass(player, "meloncore.cooldown.bypass", false)) {
            String bucket = "cmd:" + command.name().toLowerCase(Locale.ROOT);
            Duration rem = cooldowns.remaining(bucket, player.getUniqueId());
            if (!rem.isZero()) {
                messages.send(sender, "command.cooldown", Map.of("seconds", String.valueOf(Math.max(1, rem.toSeconds()))));
                return;
            }
            cooldowns.put(bucket, player.getUniqueId(), command.cooldown());
        }
        try {
            command.execute(sender, label, args);
        } catch (IllegalArgumentException ex) {
            messages.send(sender, "command.invalid-args", Map.of(
                    "error", ex.getMessage() == null ? "Invalid argument" : ex.getMessage(),
                    "usage", command.usage()
            ));
        }
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length <= 1) {
            List<String> available = new ArrayList<>();
            available.add("help");
            for (MelonSubCommand sub : subcommands.values()) {
                if (sub.permission().isEmpty() || permissions.has(sender, sub.permission())) {
                    available.add(sub.name());
                }
            }
            return filterPrefix(available, args.length == 0 ? "" : args[0]);
        }
        MelonSubCommand sub = aliasIndex.get(args[0].toLowerCase(Locale.ROOT));
        if (sub == null || (!sub.permission().isEmpty() && !permissions.has(sender, sub.permission()))) {
            return List.of();
        }
        String[] subArgs = Arrays.copyOfRange(args, 1, args.length);
        return filterPrefix(sub.tabComplete(sender, subArgs), subArgs[subArgs.length - 1]);
    }

    private void sendHelp(CommandSender sender, String label) {
        messages.send(sender, "command.help-header", Map.of("label", label));
        for (MelonSubCommand sub : subcommands.values()) {
            if (sub.permission().isEmpty() || permissions.has(sender, sub.permission())) {
                messages.sendRaw(sender,
                        "  <#5CE65C>/" + label + " " + sub.name() + " <#9CA3AF>- <#E5E7EB>" + sub.description(),
                        Map.of());
            }
        }
    }

    public static List<String> filterPrefix(List<String> candidates, String prefix) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return candidates.stream()
                .filter(Objects::nonNull)
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(lower))
                .sorted()
                .toList();
    }

    public void unregisterAllDynamic() {
        CommandMap commandMap = Bukkit.getCommandMap();
        for (Command cmd : dynamicCommands) {
            try {
                cmd.unregister(commandMap);
            } catch (Throwable ignored) {
                // Best effort on disable
            }
        }
        dynamicCommands.clear();
    }
}
