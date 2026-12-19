package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.module.ModuleContext;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Handles {@code /kit} (alias {@code /kits}) including player claims, GUI entry,
 * and admin create/edit/delete/give/reset subcommands.
 */
final class KitCommand implements MelonSubCommand {

    private static final List<String> ADMIN_SUBCOMMANDS = List.of("create", "edit", "delete", "give", "reset");

    private final KitsModule module;

    KitCommand(KitsModule module) {
        this.module = module;
    }

    @Override
    public String name() {
        return "kit";
    }

    @Override
    public List<String> aliases() {
        return List.of("kits");
    }

    @Override
    public String description() {
        return "Open the kits menu, claim a kit, or manage kits as an admin";
    }

    @Override
    public String usage() {
        return "/kit [name|gui|create|edit|delete|give|reset]";
    }

    @Override
    public String permission() {
        return "";
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        ModuleContext ctx = module.context();
        if (ctx == null || !module.isActive()) {
            if (ctx != null) {
                ctx.messages().sendRaw(sender, "<prefix><#FB7185>The kits module is currently disabled.", Map.of());
            }
            return;
        }

        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sendUsage(sender, ctx, label);
                return;
            }
            module.openKitsMenu(player);
            return;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "gui" -> {
                if (!(sender instanceof Player player)) {
                    ctx.messages().send(sender, "command.player-only");
                    return;
                }
                module.openKitsMenu(player);
            }
            case "create" -> handleCreate(sender, ctx, label, args);
            case "edit" -> handleEdit(sender, ctx, label, args);
            case "delete" -> handleDelete(sender, ctx, label, args);
            case "give" -> handleGive(sender, ctx, label, args);
            case "reset" -> handleReset(sender, ctx, label, args);
            default -> {
                if (!(sender instanceof Player player)) {
                    ctx.messages().send(sender, "command.player-only");
                    return;
                }
                module.claimKit(player, args[0]);
            }
        }
    }

    private void handleCreate(CommandSender sender, ModuleContext ctx, String label, String[] args) {
        if (!requireAdmin(sender, ctx)) {
            return;
        }
        if (args.length < 2) {
            sendUsage(sender, ctx, label + " create <id> [icon]");
            return;
        }
        String icon = args.length >= 3 ? args[2] : null;
        module.createKit(sender, args[1], icon);
    }

    private void handleEdit(CommandSender sender, ModuleContext ctx, String label, String[] args) {
        if (!requireAdmin(sender, ctx)) {
            return;
        }
        if (!(sender instanceof Player player)) {
            ctx.messages().send(sender, "command.player-only");
            return;
        }
        if (args.length < 2) {
            sendUsage(sender, ctx, label + " edit <id>");
            return;
        }
        module.openEditor(player, args[1]);
    }

    private void handleDelete(CommandSender sender, ModuleContext ctx, String label, String[] args) {
        if (!requireAdmin(sender, ctx)) {
            return;
        }
        if (args.length < 2) {
            sendUsage(sender, ctx, label + " delete <id>");
            return;
        }
        if (sender instanceof Player player) {
            module.openDeleteConfirm(player, args[1]);
        } else {
            module.deleteKit(sender, args[1]);
        }
    }

    private void handleGive(CommandSender sender, ModuleContext ctx, String label, String[] args) {
        if (!requireAdmin(sender, ctx)) {
            return;
        }
        if (args.length < 3) {
            sendUsage(sender, ctx, label + " give <player> <kit>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            ctx.messages().sendRaw(sender,
                    "<prefix><#FB7185>Player <#E5E7EB><player><#FB7185> is not online.",
                    Map.of("player", args[1]));
            return;
        }
        module.giveKit(sender, target, args[2]);
    }

    private void handleReset(CommandSender sender, ModuleContext ctx, String label, String[] args) {
        if (!requireAdmin(sender, ctx)) {
            return;
        }
        if (args.length < 2) {
            sendUsage(sender, ctx, label + " reset <player> [kit|all]");
            return;
        }
        String targetName = args[1];
        UUID targetId = null;
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            targetId = online.getUniqueId();
        } else {
            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
            if (cached != null && cached.hasPlayedBefore()) {
                targetId = cached.getUniqueId();
                if (cached.getName() != null && !cached.getName().isBlank()) {
                    targetName = cached.getName();
                }
            }
        }
        if (targetId == null) {
            ctx.messages().sendRaw(sender,
                    "<prefix><#FB7185>Could not find player <#E5E7EB><player><#FB7185>.",
                    Map.of("player", args[1]));
            return;
        }
        module.resetFor(sender, targetId, targetName, args.length >= 3 ? args[2] : null);
    }

    private boolean requireAdmin(CommandSender sender, ModuleContext ctx) {
        if (module.hasAdminPermission(sender)) {
            return true;
        }
        ctx.messages().send(sender, "command.no-permission",
                Map.of("permission", KitsModule.ADMIN_PERMISSION));
        return false;
    }

    private void sendUsage(CommandSender sender, ModuleContext ctx, String usage) {
        ctx.messages().sendRaw(sender,
                "<prefix><#E5E7EB>Usage: <#5CE65C><usage>",
                Map.of("usage", usage));
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        ModuleContext ctx = module.context();
        if (ctx == null || !module.isActive() || args == null || args.length == 0) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("gui");
            if (module.hasAdminPermission(sender)) {
                options.addAll(ADMIN_SUBCOMMANDS);
            }
            options.addAll(kitIds());
            return CommandRegistry.filterPrefix(options, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!ADMIN_SUBCOMMANDS.contains(sub) || !module.hasAdminPermission(sender)) {
            return List.of();
        }
        if (args.length == 2) {
            if ("edit".equals(sub) || "delete".equals(sub) || "create".equals(sub)) {
                return CommandRegistry.filterPrefix(kitIds(), args[1]);
            }
            if ("give".equals(sub) || "reset".equals(sub)) {
                List<String> names = new ArrayList<>();
                for (Player player : Bukkit.getOnlinePlayers()) {
                    names.add(player.getName());
                }
                return CommandRegistry.filterPrefix(names, args[1]);
            }
        }
        if (args.length == 3 && ("give".equals(sub) || "reset".equals(sub))) {
            List<String> options = kitIds();
            if ("reset".equals(sub)) {
                options.add("all");
            }
            return CommandRegistry.filterPrefix(options, args[2]);
        }
        return List.of();
    }

    private List<String> kitIds() {
        List<String> ids = new ArrayList<>();
        for (KitDefinition definition : module.allDefinitions()) {
            ids.add(definition.id());
        }
        return ids;
    }
}
