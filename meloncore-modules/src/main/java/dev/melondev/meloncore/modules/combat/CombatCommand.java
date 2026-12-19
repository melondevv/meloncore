package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /melon combat [status|untag <player>|pvp <on|off|toggle>]} subcommand handler.
 */
final class CombatCommand implements MelonSubCommand {

    private final CombatModule module;

    CombatCommand(CombatModule module) {
        this.module = module;
    }

    @Override
    public String name() {
        return "combat";
    }

    @Override
    public String description() {
        return "Inspect combat state, remove combat tags, or toggle global PvP";
    }

    @Override
    public String usage() {
        return "/melon combat [status|untag <player>|pvp <on|off|toggle>]";
    }

    @Override
    public String permission() {
        return CombatModule.ADMIN_PERMISSION;
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            module.sendCombatStatus(sender);
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "untag" -> {
                if (args.length < 2) {
                    module.send(sender, "combat-usage", Map.of());
                    return;
                }
                module.untagPlayerFromCommand(sender, args[1]);
            }
            case "pvp" -> {
                if (args.length < 2) {
                    module.send(sender, "pvp-usage", Map.of());
                    return;
                }
                module.togglePvpFromCommand(sender, args[1]);
            }
            default -> module.send(sender, "combat-usage", Map.of());
        }
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args == null || args.length == 0) {
            return List.of("status", "untag", "pvp");
        }
        if (args.length == 1) {
            return List.of("status", "untag", "pvp");
        }
        if (args.length == 2) {
            String action = args[0].toLowerCase(Locale.ROOT);
            if ("pvp".equals(action)) {
                return List.of("on", "off", "toggle");
            }
            if ("untag".equals(action)) {
                List<String> names = new ArrayList<>();
                try {
                    if (Bukkit.getServer() != null) {
                        for (Player player : Bukkit.getOnlinePlayers()) {
                            names.add(player.getName());
                        }
                    }
                } catch (Throwable ignored) {
                    // No server available
                }
                return names;
            }
        }
        return List.of();
    }
}
