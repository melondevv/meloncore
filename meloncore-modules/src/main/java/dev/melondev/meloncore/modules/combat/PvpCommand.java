package dev.melondev.meloncore.modules.combat;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Standalone {@code /pvp [on|off|toggle|status]} command (permission {@code meloncore.pvp.toggle}).
 */
final class PvpCommand implements MelonSubCommand {

    private final CombatModule module;

    PvpCommand(CombatModule module) {
        this.module = module;
    }

    @Override
    public String name() {
        return "pvp";
    }

    @Override
    public String description() {
        return "Toggle or inspect global PvP";
    }

    @Override
    public String usage() {
        return "/pvp [on|off|toggle|status]";
    }

    @Override
    public String permission() {
        return CombatModule.PVP_TOGGLE_PERMISSION;
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        String action = args == null || args.length == 0 ? "toggle" : args[0].toLowerCase(Locale.ROOT);
        if ("status".equals(action)) {
            module.send(sender, module.isPvpEnabled() ? "pvp-status-enabled" : "pvp-status-disabled", Map.of());
            return;
        }
        module.togglePvpFromCommand(sender, action);
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args == null || args.length <= 1) {
            return List.of("on", "off", "toggle", "status");
        }
        return List.of();
    }
}
