package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * {@code /melon altar [create|setblock|remove|list|gui]} administration command.
 */
public class AltarCommand implements MelonSubCommand {

    private static final String PERMISSION = "meloncore.custom.admin";
    private static final List<String> SUBCOMMANDS = List.of("create", "setblock", "remove", "list", "gui");

    private final CustomContentModule module;

    public AltarCommand(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @Override
    public String name() {
        return "altar";
    }

    @Override
    public List<String> aliases() {
        return List.of("altars");
    }

    @Override
    public String description() {
        return "Create and manage altar ritual locations";
    }

    @Override
    public String usage() {
        return "/melon altar [create <id>|setblock <id>|remove <id>|list|gui]";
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
            case "create" -> handleCreate(sender, args);
            case "setblock" -> handleSetBlock(sender, args);
            case "remove" -> handleRemove(sender, args);
            case "list" -> handleList(sender);
            case "gui" -> handleGui(sender);
            default -> sendHelp(sender, label);
        }
    }

    private void handleCreate(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            module.send(sender, "<prefix><#FB7185>Only players can create altars at a target block.");
            return;
        }
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon altar create <id>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!AltarRegistry.isValidId(id)) {
            module.send(sender, "<prefix><#FB7185>Invalid id. Use lowercase letters, numbers, '_' or '-'.");
            return;
        }
        if (module.altarRegistry().get(id) != null) {
            module.send(sender, "<prefix><#FB7185>Altar <#E5E7EB>" + id + " <#FB7185>already exists.");
            return;
        }
        Block target = player.getTargetBlockExact(8);
        if (target == null) {
            module.send(sender, "<prefix><#FB7185>Look at a block within 8 blocks to place the altar.");
            return;
        }
        CustomContentSettings settings = module.settings();
        AltarDefinition altar = new AltarDefinition(
                id,
                target.getWorld().getName(),
                target.getX(),
                target.getY(),
                target.getZ(),
                target.getType(),
                settings.defaultRitualDurationSeconds(),
                "#5CE65C",
                List.of(),
                new AltarDefinition.Reward(Material.DIAMOND, null, 1),
                settings.ritualBroadcast(),
                ""
        );
        module.altarRegistry().put(altar);
        module.audit(sender, "altar-create", id, target.getWorld().getName() + " "
                + target.getX() + "," + target.getY() + "," + target.getZ());
        module.send(sender, "<prefix><#5CE65C>Created altar <#E5E7EB>" + id + " <#5CE65C>at the targeted block.");
        module.send(sender, "  <#9CA3AF>Edit <#E5E7EB>data/altars.yml <#9CA3AF>to configure ingredients and reward before use.");
    }

    private void handleSetBlock(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            module.send(sender, "<prefix><#FB7185>Only players can move altar blocks.");
            return;
        }
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon altar setblock <id>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        AltarDefinition existing = module.altarRegistry().get(id);
        if (existing == null) {
            module.send(sender, "<prefix><#FB7185>No altar named <#E5E7EB>" + id + "<#FB7185>.");
            return;
        }
        Block target = player.getTargetBlockExact(8);
        if (target == null) {
            module.send(sender, "<prefix><#FB7185>Look at a block within 8 blocks to move the altar.");
            return;
        }
        AltarDefinition updated = existing.withLocation(
                target.getWorld().getName(), target.getX(), target.getY(), target.getZ(), target.getType());
        module.altarRegistry().put(updated);
        module.audit(sender, "altar-setblock", id, target.getWorld().getName() + " "
                + target.getX() + "," + target.getY() + "," + target.getZ());
        module.send(sender, "<prefix><#5CE65C>Moved altar <#E5E7EB>" + id + " <#5CE65C>to the targeted block.");
    }

    private void handleRemove(CommandSender sender, String[] args) {
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/melon altar remove <id>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (module.ritualManager() != null && module.ritualManager().isActive(id)) {
            module.ritualManager().cancel(id, "altar remove", true);
        }
        if (!module.altarRegistry().remove(id)) {
            module.send(sender, "<prefix><#FB7185>No altar named <#E5E7EB>" + id + "<#FB7185>.");
            return;
        }
        module.audit(sender, "altar-remove", id, "removed");
        module.send(sender, "<prefix><#5CE65C>Removed altar <#E5E7EB>" + id + "<#5CE65C>.");
    }

    private void handleList(CommandSender sender) {
        List<AltarDefinition> altars = module.altarRegistry().all();
        module.send(sender, "<prefix><#5CE65C>Altars <#9CA3AF>(" + altars.size() + "):");
        if (altars.isEmpty()) {
            module.send(sender, "  <#9CA3AF>None configured.");
            return;
        }
        for (AltarDefinition altar : altars) {
            boolean active = module.ritualManager() != null && module.ritualManager().isActive(altar.id());
            module.send(sender, "  <#E5E7EB>• " + altar.id() + " <#9CA3AF>[" + altar.worldName()
                    + " " + (int) Math.floor(altar.x()) + "," + (int) Math.floor(altar.y())
                    + "," + (int) Math.floor(altar.z()) + "] <#5CE65C>" + altar.ingredients().size()
                    + " ingredient(s) <#9CA3AF>| " + (active ? "<#FBBF24>ACTIVE" : "<#9CA3AF>idle"));
        }
    }

    private void handleGui(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            module.send(sender, "<prefix><#FB7185>Only players can open the altars menu.");
            return;
        }
        module.openAltarsMenu(player);
    }

    private void sendHelp(CommandSender sender, String label) {
        module.send(sender, "<prefix><#5CE65C><bold>Altar Commands</bold> <#9CA3AF>(/" + label + "):");
        module.send(sender, "  <#E5E7EB>/" + label + " altar create <id> <#9CA3AF>- create at targeted block");
        module.send(sender, "  <#E5E7EB>/" + label + " altar setblock <id>");
        module.send(sender, "  <#E5E7EB>/" + label + " altar remove <id>");
        module.send(sender, "  <#E5E7EB>/" + label + " altar list");
        module.send(sender, "  <#E5E7EB>/" + label + " altar gui");
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            return args.length == 0 ? SUBCOMMANDS : filter(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && ("setblock".equals(sub) || "remove".equals(sub))) {
            List<String> ids = new ArrayList<>();
            if (module.altarRegistry() != null) {
                ids.addAll(module.altarRegistry().ids());
            }
            return filter(ids, args[1]);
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
