package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.command.MelonSubCommand;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Administrative command {@code /melon defensive [status|xray-status|alerts <on|off>|antialt <player|exempt>]}.
 */
final class DefensiveCommand implements MelonSubCommand {

    private final DefensiveModule module;

    DefensiveCommand(DefensiveModule module) {
        this.module = module;
    }

    @Override
    public String name() {
        return "defensive";
    }

    @Override
    public List<String> aliases() {
        return List.of();
    }

    @Override
    public String description() {
        return "Defensive status, read-only Paper Anti-Xray audit, alerts and Anti-Alt exemptions";
    }

    @Override
    public String usage() {
        return "/melon defensive <status|xray-status|alerts <on|off>|antialt <player|exempt <player|list>|status>>";
    }

    @Override
    public String permission() {
        return DefensiveModule.PERM_ADMIN;
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        if (module.permissions() == null || !module.permissions().has(sender, DefensiveModule.PERM_ADMIN)) {
            module.sendRaw(sender, "<prefix><#FB7185>You lack permission (<#9CA3AF>" + DefensiveModule.PERM_ADMIN + "<#FB7185>).");
            return;
        }
        if (args == null || args.length == 0) {
            sendStatus(sender);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status" -> sendStatus(sender);
            case "xray-status" -> sendXrayStatus(sender);
            case "alerts" -> handleAlerts(sender, args);
            case "antialt" -> handleAntiAlt(sender, args);
            default -> module.sendRaw(sender, "<#FB7185>Unknown defensive subcommand. Use <#5CE65C>/melon defensive status<#FB7185>.");
        }
    }

    private void sendStatus(CommandSender sender) {
        for (String line : module.statusLines()) {
            module.sendRaw(sender, line);
        }
    }

    private void sendXrayStatus(CommandSender sender) {
        PaperAntiXrayAuditor.Report report = module.runXrayAudit();
        module.sendRaw(sender, "<#5CE65C><bold>Paper Anti-Xray Auditor</bold> <#9CA3AF>(read-only; no files were modified)");
        if (!report.filePresent()) {
            module.sendRaw(sender, "<#FBBF24>Not found: <#E5E7EB>" + report.relativePath());
        } else if (!report.readable()) {
            module.sendRaw(sender, "<#FB7185>Unreadable: <#E5E7EB>" + report.relativePath());
        } else {
            module.sendRaw(sender, "<#9CA3AF>anti-xray.enabled: "
                    + (report.antiXrayEnabled() ? "<#5CE65C>true" : "<#FB7185>false")
                    + " <#9CA3AF>engine-mode: <#E5E7EB>" + report.engineMode()
                    + " <#9CA3AF>hidden-blocks: <#E5E7EB>" + report.hiddenBlockCount()
                    + " <#9CA3AF>replacement-blocks: <#E5E7EB>" + report.replacementBlockCount());
        }
        for (String recommendation : report.recommendations()) {
            module.sendRaw(sender, "<#9CA3AF>• <#E5E7EB>" + recommendation);
        }
        module.auditAdmin(sender, "xray-audit", report.relativePath(), report.summary());
    }

    private void handleAlerts(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            module.sendRaw(sender, "<prefix><#FB7185>This subcommand can only be used by a player.");
            return;
        }
        if (args.length < 2) {
            boolean enabled = module.isAlertsEnabled(player);
            module.sendRaw(sender, "<#9CA3AF>Defensive staff alerts are currently " + (enabled ? "<#5CE65C>ON" : "<#FB7185>OFF")
                    + "<#9CA3AF>. Usage: <#E5E7EB>/melon defensive alerts on|off");
            return;
        }
        String mode = args[1].toLowerCase(Locale.ROOT);
        if ("on".equals(mode)) {
            module.setAlerts(player, true);
            module.sendRaw(sender, "<prefix><#5CE65C>Defensive staff alerts enabled for this session.");
        } else if ("off".equals(mode)) {
            module.setAlerts(player, false);
            module.sendRaw(sender, "<prefix><#9CA3AF>Defensive staff alerts muted for this session.");
        } else {
            module.sendRaw(sender, "<#FB7185>Usage: <#E5E7EB>/melon defensive alerts on|off");
        }
    }

    private void handleAntiAlt(CommandSender sender, String[] args) {
        AntiAltService service = module.antiAltService();
        if (service == null) {
            module.sendRaw(sender, "<#FB7185>Anti-alt service is not available.");
            return;
        }
        if (args.length < 2 || "status".equalsIgnoreCase(args[1])) {
            sendAntiAltSummary(sender, service);
            return;
        }
        if ("exempt".equalsIgnoreCase(args[1])) {
            if (args.length < 3) {
                module.sendRaw(sender, "<#FB7185>Usage: <#E5E7EB>/melon defensive antialt exempt [player|list]");
                return;
            }
            if ("list".equalsIgnoreCase(args[2])) {
                sendAntiAltExemptList(sender, service);
                return;
            }
            UUID targetId = resolveKnownUuid(service, args[2]);
            if (targetId == null) {
                module.sendRaw(sender, "<#FB7185>Unknown player or UUID. Use a player name or a previously seen UUID.");
                return;
            }
            boolean nowExempt = service.toggleExemptUuid(targetId);
            module.sendRaw(sender, "<prefix><#5CE65C>Anti-alt UUID exemption for <#E5E7EB>" + targetId
                    + (nowExempt ? " <#5CE65C>enabled." : " <#FB7185>removed."));
            module.auditAdmin(sender, "antialt-exempt", targetId.toString(), nowExempt ? "enabled" : "disabled");
            return;
        }

        UUID targetId = resolveKnownUuid(service, args[1]);
        if (targetId == null) {
            module.sendRaw(sender, "<#FB7185>Unknown player or UUID. Only online players or hashed records can be viewed.");
            return;
        }
        String hash = service.hashFor(targetId);
        boolean uuidExempt = service.isUuidExempt(targetId);
        boolean hashExempt = hash != null && service.isHashExempt(hash);
        int linked = hash == null ? 0 : service.linkedCount(hash);
        String name = null;
        try {
            Player online = Bukkit.getPlayer(targetId);
            if (online != null) {
                name = online.getName();
            }
        } catch (RuntimeException ignored) {
            name = null;
        }
        module.sendRaw(sender, "<#5CE65C><bold>Anti-Alt Player Info</bold> <#9CA3AF>(salted HMAC hash only; raw IP never stored)");
        module.sendRaw(sender, "<#9CA3AF>Player: <#E5E7EB>" + (name == null ? targetId.toString() : name + " (" + targetId + ")"));
        module.sendRaw(sender, "<#9CA3AF>IP hash: <#E5E7EB>" + (hash == null ? "no recorded join" : shortHash(hash)));
        module.sendRaw(sender, "<#9CA3AF>Linked accounts: <#E5E7EB>" + linked
                + " <#9CA3AF>limit: <#E5E7EB>" + module.settings().antiAlt().maxAccountsPerIp());
        module.sendRaw(sender, "<#9CA3AF>Exempt UUID: " + yesNo(uuidExempt) + " <#9CA3AF>Exempt hash: " + yesNo(hashExempt));
        module.auditAdmin(sender, "antialt-view", targetId.toString(), "viewed hashed anti-alt info");
    }

    private void sendAntiAltSummary(CommandSender sender, AntiAltService service) {
        DefensiveSettings current = module.settings();
        module.sendRaw(sender, "<#5CE65C><bold>Anti-Alt Summary</bold> <#9CA3AF>(privacy-first salted HMAC hashes; no raw IPs stored)");
        module.sendRaw(sender, "<#9CA3AF>Enabled: " + (current.antiAlt().enabled() ? "<#5CE65C>ON" : "<#FB7185>OFF")
                + " <#9CA3AF>Max accounts per IP: <#E5E7EB>" + current.antiAlt().maxAccountsPerIp()
                + " <#9CA3AF>Mode: <#E5E7EB>" + (current.antiAlt().alertOnly() ? "alert-only" : "block"));
        module.sendRaw(sender, "<#9CA3AF>Exempt UUIDs: <#E5E7EB>" + service.exemptUuids().size()
                + " <#9CA3AF>Exempt IP hashes: <#E5E7EB>" + service.exemptHashes().size());
    }

    private void sendAntiAltExemptList(CommandSender sender, AntiAltService service) {
        module.sendRaw(sender, "<#5CE65C><bold>Anti-Alt Exemptions</bold>");
        if (service.exemptUuids().isEmpty() && service.exemptHashes().isEmpty()) {
            module.sendRaw(sender, "<#9CA3AF>No UUID or IP-hash exemptions configured.");
            return;
        }
        for (UUID id : service.exemptUuids()) {
            module.sendRaw(sender, "<#9CA3AF>UUID: <#E5E7EB>" + id);
        }
        for (String hash : service.exemptHashes()) {
            module.sendRaw(sender, "<#9CA3AF>Hash: <#E5E7EB>" + shortHash(hash));
        }
    }

    private static String yesNo(boolean value) {
        return value ? "<#5CE65C>YES" : "<#FB7185>NO";
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isEmpty()) {
            return "unknown";
        }
        return hash.length() <= 12 ? hash : hash.substring(0, 12) + "...";
    }

    private static UUID resolveKnownUuid(AntiAltService service, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            Player online = Bukkit.getPlayerExact(raw);
            if (online != null) {
                return online.getUniqueId();
            }
        } catch (RuntimeException ignored) {
            // Fall through to UUID or hashed record lookup
        }
        try {
            UUID candidate = UUID.fromString(raw.trim());
            if (service.isUuidExempt(candidate) || service.hashFor(candidate) != null) {
                return candidate;
            }
        } catch (IllegalArgumentException ignored) {
            // Not a UUID
        }
        return null;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args == null || args.length == 0) {
            return List.of("status", "xray-status", "alerts", "antialt");
        }
        if (args.length == 1) {
            return CommandRegistry.filterPrefix(List.of("status", "xray-status", "alerts", "antialt"), args[0]);
        }
        if (args.length == 2) {
            if ("alerts".equalsIgnoreCase(args[0])) {
                return CommandRegistry.filterPrefix(List.of("on", "off"), args[1]);
            }
            if ("antialt".equalsIgnoreCase(args[0])) {
                List<String> options = new ArrayList<>();
                options.add("status");
                options.add("exempt");
                options.addAll(onlinePlayerNames());
                return CommandRegistry.filterPrefix(options, args[1]);
            }
        }
        if (args.length == 3 && "antialt".equalsIgnoreCase(args[0]) && "exempt".equalsIgnoreCase(args[1])) {
            List<String> options = new ArrayList<>();
            options.add("list");
            options.addAll(onlinePlayerNames());
            return CommandRegistry.filterPrefix(options, args[2]);
        }
        return List.of();
    }

    private static List<String> onlinePlayerNames() {
        List<String> names = new ArrayList<>();
        try {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player != null && player.getName() != null) {
                    names.add(player.getName());
                }
            }
        } catch (RuntimeException ignored) {
            // No server available
        }
        return names;
    }
}
