package dev.melondev.meloncore.core.command;

import org.bukkit.command.CommandSender;

import java.time.Duration;
import java.util.List;

/**
 * Contract for subcommands routed under {@code /melon <subcommand>} (alias {@code /mc <subcommand>})
 * as well as standalone top-level commands registered via {@link CommandRegistry}.
 */
public interface MelonSubCommand {

    String name();

    default List<String> aliases() {
        return List.of();
    }

    String description();

    String usage();

    String permission();

    default boolean playerOnly() {
        return false;
    }

    default Duration cooldown() {
        return Duration.ZERO;
    }

    void execute(CommandSender sender, String label, String[] args);

    default List<String> tabComplete(CommandSender sender, String[] args) {
        return List.of();
    }
}
