package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Standalone {@code /afk} toggle command.
 */
final class AfkCommand implements MelonSubCommand {

    private final RestrictionsModule module;

    AfkCommand(RestrictionsModule module) {
        this.module = module;
    }

    @Override
    public String name() {
        return "afk";
    }

    @Override
    public String description() {
        return "Toggle your AFK status";
    }

    @Override
    public String usage() {
        return "/afk";
    }

    @Override
    public String permission() {
        return RestrictionsModule.AFK_PERMISSION;
    }

    @Override
    public boolean playerOnly() {
        return true;
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        if (sender instanceof Player player) {
            module.toggleAfk(player);
        }
    }
}
