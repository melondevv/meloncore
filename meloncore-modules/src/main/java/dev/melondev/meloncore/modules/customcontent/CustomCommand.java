package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * {@code /melon custom <give|save|delete|list|gui|reset>} administration command.
 */
public class CustomCommand implements MelonSubCommand {

    private static final String PERMISSION = "meloncore.custom.admin";
    private static final List<String> SUBCOMMANDS = List.of("give", "save", "delete", "list", "gui", "reset");

    private final CustomContentModule module;

    public CustomCommand(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @Override
    public String name() {
        return "custom";
    }

    @Override
    public List<String> aliases() {
        return List.of("cc");
    }

    @Override
    public String description() {
        return "Manage custom items, one-craft resets and recipe viewer";
    }

    @Override
    public String usage() {
        return "/melon custom <give|save|delete|list|gui|reset> [args]";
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
        if (args.length == 0) {
            sendHelp(sender, label);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> handleGive(sender, args);
            case "save" -> handleSave(sender, args);
            case "delete" -> handleDelete(sender, args);
            case "list" -> handleList(sender);
            case "gui" -> handleGui(sender);
            case "reset" -> handleReset(sender, args);
            default -> sendHelp(sender, label);
        }
    }

    private void handleGive(CommandSender sender, String[] args) {
        if (args.length < 3) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon custom give <player> <id> [amount]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            module.send(sender, "<prefix><#FB7185>Player <#E5E7EB>" + args[1] + " <#FB7185>is not online.");
            return;
        }
        String id = args[2].toLowerCase(Locale.ROOT);
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (NumberFormatException ex) {
                module.send(sender, "<prefix><#FB7185>Amount must be a positive integer.");
                return;
            }
        }
        if (amount <= 0) {
            module.send(sender, "<prefix><#FB7185>Amount must be a positive integer.");
            return;
        }
        Optional<ItemStack> item = module.createCustomItem(id, amount);
        if (item.isEmpty()) {
            module.send(sender, "<prefix><#FB7185>Unknown custom item <#E5E7EB>" + id + "<#FB7185>.");
            return;
        }
        module.giveOrDrop(target, item.get());
        module.audit(sender, "custom-give", target.getName(), id + " x" + item.get().getAmount());
        module.send(sender, "<prefix><#5CE65C>Gave <#E5E7EB>" + item.get().getAmount() + "x " + id
                + " <#5CE65C>to <#E5E7EB>" + target.getName() + "<#5CE65C>.");
    }

    private void handleSave(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            module.send(sender, "<prefix><#FB7185>Only players can save held items.");
            return;
        }
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon custom save <id>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!CustomItemRegistry.isValidId(id)) {
            module.send(sender, "<prefix><#FB7185>Invalid id. Use lowercase letters, numbers, '_' or '-'.");
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held == null || MaterialChecks.isAirLike(held.getType())) {
            module.send(sender, "<prefix><#FB7185>Hold the item you want to save in your main hand.");
            return;
        }
        if (!module.itemRegistry().saveHeldItem(id, held)) {
            module.send(sender, "<prefix><#FB7185>Could not save that item as <#E5E7EB>" + id + "<#FB7185>.");
            return;
        }
        module.audit(sender, "custom-save", id, held.getType().name() + " x" + held.getAmount());
        module.send(sender, "<prefix><#5CE65C>Saved held item as custom item <#E5E7EB>" + id + "<#5CE65C>.");
    }

    private void handleDelete(CommandSender sender, String[] args) {
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon custom delete <id>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!module.itemRegistry().delete(id)) {
            module.send(sender, "<prefix><#FB7185>No custom item named <#E5E7EB>" + id + "<#FB7185>.");
            return;
        }
        module.audit(sender, "custom-delete", id, "deleted");
        module.send(sender, "<prefix><#5CE65C>Deleted custom item <#E5E7EB>" + id + "<#5CE65C>.");
    }

    private void handleList(CommandSender sender) {
        List<String> items = new ArrayList<>(module.customItemIds());
        module.send(sender, "<prefix><#5CE65C>Custom items <#9CA3AF>(" + items.size() + "):");
        if (items.isEmpty()) {
            module.send(sender, "  <#9CA3AF>None configured.");
        } else {
            for (String id : items) {
                module.send(sender, "  <#E5E7EB>• " + id);
            }
        }
        List<String> claimed = new ArrayList<>(module.oneCraftStore() == null ? List.of() : module.oneCraftStore().claimedIds());
        module.send(sender, "<prefix><#5CE65C>Claimed one-craft items <#9CA3AF>(" + claimed.size() + "):");
        if (claimed.isEmpty()) {
            module.send(sender, "  <#9CA3AF>None claimed.");
        } else {
            for (String id : claimed) {
                module.send(sender, "  <#FBBF24>• " + id);
            }
        }
    }

    private void handleGui(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            module.send(sender, "<prefix><#FB7185>Only players can open the custom content menu.");
            return;
        }
        module.openItemsMenu(player);
    }

    private void handleReset(CommandSender sender, String[] args) {
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon custom reset <one-craft-id>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (module.oneCraftStore() == null || !module.oneCraftStore().reset(id)) {
            module.send(sender, "<prefix><#FB7185>One-craft item <#E5E7EB>" + id + " <#FB7185>is not currently claimed.");
            return;
        }
        module.audit(sender, "one-craft-reset", id, "claim cleared");
        module.send(sender, "<prefix><#5CE65C>Reset one-craft claim for <#E5E7EB>" + id
                + " <#5CE65C>— it can now be crafted once again.");
    }

    private void sendHelp(CommandSender sender, String label) {
        module.send(sender, "<prefix><#5CE65C><bold>Custom Content Commands</bold> <#9CA3AF>(/" + label + "):");
        module.send(sender, "  <#E5E7EB>/" + label + " custom give <player> <id> [amount]");
        module.send(sender, "  <#E5E7EB>/" + label + " custom save <id> <#9CA3AF>- save held item");
        module.send(sender, "  <#E5E7EB>/" + label + " custom delete <id>");
        module.send(sender, "  <#E5E7EB>/" + label + " custom list");
        module.send(sender, "  <#E5E7EB>/" + label + " custom gui <#9CA3AF>- items & recipes viewer");
        module.send(sender, "  <#E5E7EB>/" + label + " custom reset <one-craft-id>");
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            return args.length == 0 ? SUBCOMMANDS : filter(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "give" -> filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
                case "save" -> List.of("<id>");
                case "delete" -> filter(new ArrayList<>(module.customItemIds()), args[1]);
                case "reset" -> filter(new ArrayList<>(module.oneCraftStore() == null ? List.of() : module.oneCraftStore().claimedIds()), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3 && "give".equals(sub)) {
            return filter(new ArrayList<>(module.customItemIds()), args[2]);
        }
        if (args.length == 4 && "give".equals(sub)) {
            return filter(List.of("1", "2", "8", "16", "32", "64"), args[3]);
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
