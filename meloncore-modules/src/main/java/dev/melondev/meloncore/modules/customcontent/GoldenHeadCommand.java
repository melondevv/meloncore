package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Standalone {@code /goldenhead give <player> [amount]} command.
 */
public class GoldenHeadCommand implements MelonSubCommand {

    private static final String PERMISSION = "meloncore.goldenhead.give";

    private final CustomContentModule module;

    public GoldenHeadCommand(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @Override
    public String name() {
        return "goldenhead";
    }

    @Override
    public List<String> aliases() {
        return List.of("ghead");
    }

    @Override
    public String description() {
        return "Give golden heads to a player";
    }

    @Override
    public String usage() {
        return "/goldenhead give <player> [amount]";
    }

    @Override
    public String permission() {
        return PERMISSION;
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        if (!module.isEnabled()) {
            module.send(sender, "<prefix><#FB7185>The custom-content module is currently disabled.");
            return;
        }
        if (args.length < 2 || !"give".equalsIgnoreCase(args[0])) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>" + usage());
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            module.send(sender, "<prefix><#FB7185>Player <#E5E7EB>" + args[1] + " <#FB7185>is not online.");
            return;
        }
        int amount = 1;
        if (args.length >= 3) {
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException ex) {
                module.send(sender, "<prefix><#FB7185>Amount must be a positive integer.");
                return;
            }
        }
        if (amount <= 0) {
            module.send(sender, "<prefix><#FB7185>Amount must be a positive integer.");
            return;
        }
        int safeAmount = Math.min(amount, 64);
        ItemStack head = module.goldenHeadManager() != null
                ? module.goldenHeadManager().createGoldenHead(safeAmount)
                : GoldenHeadManager.createGoldenHeadStack(safeAmount);
        module.giveOrDrop(target, head);
        module.audit(sender, "goldenhead-give", target.getName(), "x" + safeAmount);
        module.send(sender, "<prefix><#5CE65C>Gave <#E5E7EB>" + safeAmount + "x Golden Head <#5CE65C>to <#E5E7EB>"
                + target.getName() + "<#5CE65C>.");
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            return args.length == 0 ? List.of("give") : filter(List.of("give"), args[0]);
        }
        if (args.length == 2 && "give".equalsIgnoreCase(args[0])) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        if (args.length == 3 && "give".equalsIgnoreCase(args[0])) {
            return filter(List.of("1", "2", "4", "8"), args[2]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(Objects::nonNull)
                .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(lower))
                .sorted()
                .toList();
    }
}
