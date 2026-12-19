package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Standalone {@code /ritual [list|info <id>|cancel [id]]} player command.
 */
public class RitualCommand implements MelonSubCommand {

    private static final String PERMISSION = "meloncore.ritual.use";
    private static final List<String> SUBCOMMANDS = List.of("list", "info", "cancel");

    private final CustomContentModule module;

    public RitualCommand(CustomContentModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    @Override
    public String name() {
        return "ritual";
    }

    @Override
    public List<String> aliases() {
        return List.of("rituals");
    }

    @Override
    public String description() {
        return "View altars and rituals or cancel your active ritual";
    }

    @Override
    public String usage() {
        return "/ritual [list|info <id>|cancel [id]]";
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
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> handleList(sender);
            case "info" -> handleInfo(sender, args);
            case "cancel" -> handleCancel(sender, args);
            default -> sendHelp(sender);
        }
    }

    private void handleList(CommandSender sender) {
        List<AltarDefinition> altars = module.altarRegistry().all();
        module.send(sender, "<prefix><#5CE65C>Altars & Rituals <#9CA3AF>(" + altars.size() + "):");
        if (altars.isEmpty()) {
            module.send(sender, "  <#9CA3AF>No altars are configured.");
            return;
        }
        for (AltarDefinition altar : altars) {
            RitualSession session = module.ritualManager() == null ? null : module.ritualManager().activeSession(altar.id());
            String status = session == null
                    ? "<#9CA3AF>idle"
                    : "<#FBBF24>active <#9CA3AF>(" + String.format(Locale.ROOT, "%.1fs", session.remainingTicks() / 20.0D) + ")";
            module.send(sender, "  <#E5E7EB>• " + altar.id() + " <#9CA3AF>- " + status);
        }
        module.send(sender, "  <#9CA3AF>Use <#E5E7EB>/ritual info <id> <#9CA3AF>for ingredients and rewards.");
    }

    private void handleInfo(CommandSender sender, String[] args) {
        if (args.length < 2) {
            module.send(sender, "<prefix><#FB7185>Usage: <#E5E7EB>/ritual info <id>");
            return;
        }
        AltarDefinition altar = module.altarRegistry().get(args[1]);
        if (altar == null) {
            module.send(sender, "<prefix><#FB7185>Unknown altar <#E5E7EB>" + args[1] + "<#FB7185>.");
            return;
        }
        module.send(sender, "<prefix><#5CE65C><bold>" + altar.id() + "</bold> <#9CA3AF>(altar):");
        module.send(sender, "  <#9CA3AF>Location: <#E5E7EB>" + altar.worldName() + " "
                + (int) Math.floor(altar.x()) + ", " + (int) Math.floor(altar.y()) + ", " + (int) Math.floor(altar.z()));
        module.send(sender, "  <#9CA3AF>Duration: <#E5E7EB>" + altar.durationSeconds() + "s <#9CA3AF>| Block: <#E5E7EB>" + altar.blockType().name());
        if (altar.ingredients().isEmpty()) {
            module.send(sender, "  <#9CA3AF>Ingredients: <#FB7185>not configured");
        } else {
            StringBuilder ingredients = new StringBuilder();
            for (AltarIngredient ingredient : altar.ingredients()) {
                if (ingredients.length() > 0) {
                    ingredients.append(", ");
                }
                ingredients.append(ingredient.material().name()).append(" x").append(ingredient.amount());
            }
            module.send(sender, "  <#9CA3AF>Ingredients: <#E5E7EB>" + ingredients);
        }
        String reward = altar.reward().isCustom()
                ? "custom:" + altar.reward().customItemId()
                : altar.reward().material().name();
        module.send(sender, "  <#9CA3AF>Reward: <#5CE65C>" + reward + " <#9CA3AF>x" + altar.reward().amount());
        RitualSession session = module.ritualManager() == null ? null : module.ritualManager().activeSession(altar.id());
        if (session == null) {
            module.send(sender, "  <#9CA3AF>Status: <#E5E7EB>idle");
        } else {
            module.send(sender, "  <#9CA3AF>Status: <#FBBF24>active <#9CA3AF>- "
                    + String.format(Locale.ROOT, "%.1fs", session.remainingTicks() / 20.0D) + " remaining");
        }
    }

    private void handleCancel(CommandSender sender, String[] args) {
        if (args.length >= 2) {
            String id = args[1].toLowerCase(Locale.ROOT);
            if (sender instanceof Player player && !module.ctx().permissions().has(player, "meloncore.custom.admin")) {
                RitualSession session = module.ritualManager().activeSession(id);
                if (session == null || !session.playerId().equals(player.getUniqueId())) {
                    module.send(sender, "<prefix><#FB7185>You can only cancel your own ritual.");
                    return;
                }
            }
            boolean cancelled = module.ritualManager().cancel(id, "command", true);
            if (!cancelled) {
                module.send(sender, "<prefix><#FB7185>No active ritual at altar <#E5E7EB>" + id + "<#FB7185>.");
                return;
            }
            module.audit(sender, "ritual-cancel", id, "command cancel + refund");
            module.send(sender, "<prefix><#5CE65C>Cancelled the ritual at <#E5E7EB>" + id
                    + " <#5CE65C>and refunded consumed ingredients.");
            return;
        }
        if (!(sender instanceof Player player)) {
            module.send(sender, "<prefix><#FB7185>Console must specify an altar id: <#E5E7EB>/ritual cancel <id>");
            return;
        }
        int cancelled = module.ritualManager().cancelForPlayer(player.getUniqueId(), "command", true);
        if (cancelled <= 0) {
            module.send(sender, "<prefix><#FB7185>You do not have an active ritual.");
            return;
        }
        module.send(sender, "<prefix><#5CE65C>Your ritual was cancelled and your ingredients were refunded.");
    }

    private void sendHelp(CommandSender sender) {
        module.send(sender, "<prefix><#5CE65C><bold>Ritual Commands</bold> <#9CA3AF>(/ritual):");
        module.send(sender, "  <#E5E7EB>/ritual list");
        module.send(sender, "  <#E5E7EB>/ritual info <id>");
        module.send(sender, "  <#E5E7EB>/ritual cancel [id]");
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            return args.length == 0 ? SUBCOMMANDS : filter(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && ("info".equals(sub) || "cancel".equals(sub))) {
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
