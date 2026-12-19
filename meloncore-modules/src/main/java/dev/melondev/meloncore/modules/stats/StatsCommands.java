package dev.melondev.meloncore.modules.stats;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.module.ModuleContext;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Registers the standalone {@code /stats}, {@code /leaderboard} (alias {@code /lb}, {@code /top})
 * and {@code /achievements} commands for the stats module.
 */
final class StatsCommands {

    private StatsCommands() {}

    static void register(StatsModule module, ModuleContext ctx) {
        ctx.commands().registerStandalone(statsCommand(module, ctx));
        ctx.commands().registerStandalone(leaderboardCommand(module, ctx));
        ctx.commands().registerStandalone(achievementsCommand(module));
    }

    private static MelonSubCommand statsCommand(StatsModule module, ModuleContext ctx) {
        return new MelonSubCommand() {
            @Override public String name() { return "stats"; }
            @Override public String description() { return "View your or another player's statistics"; }
            @Override public String usage() { return "/stats [player]"; }
            @Override public String permission() { return "meloncore.stats.view"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                if (!(sender instanceof Player player) || !module.isActive()) {
                    return;
                }
                if (args.length == 0) {
                    module.openStats(player, player.getUniqueId());
                    return;
                }
                String targetName = args[0];
                Player online = Bukkit.getPlayerExact(targetName);
                UUID targetId;
                if (online != null) {
                    targetId = online.getUniqueId();
                } else {
                    OfflinePlayer offline = null;
                    try {
                        offline = Bukkit.getOfflinePlayer(targetName);
                    } catch (Throwable ignored) {
                        // Treated as unknown player below
                    }
                    if (offline == null || (!offline.hasPlayedBefore() && !offline.isOnline())) {
                        module.sendTemplate(player, module.settings().playerNotFoundMessage(),
                                Map.of("name", targetName));
                        return;
                    }
                    targetId = offline.getUniqueId();
                }
                if (!targetId.equals(player.getUniqueId())
                        && !ctx.permissions().has(player, "meloncore.stats.others")) {
                    module.sendNoPermission(player, "meloncore.stats.others");
                    return;
                }
                module.openStats(player, targetId);
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String[] args) {
                if (args.length <= 1 && ctx.permissions().has(sender, "meloncore.stats.others")) {
                    return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
                }
                return List.of();
            }
        };
    }

    private static MelonSubCommand leaderboardCommand(StatsModule module, ModuleContext ctx) {
        return new MelonSubCommand() {
            @Override public String name() { return "leaderboard"; }
            @Override public List<String> aliases() { return List.of("lb", "top"); }
            @Override public String description() { return "Browse cached player leaderboards"; }
            @Override public String usage() { return "/leaderboard [metric]"; }
            @Override public String permission() { return "meloncore.leaderboard.view"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                if (!(sender instanceof Player player) || !module.isActive()) {
                    return;
                }
                String metricKey = args.length == 0 ? StatsMetric.KILLS.key() : args[0];
                if (StatsMetric.parse(metricKey).isEmpty()) {
                    Map<String, String> placeholders = new LinkedHashMap<>();
                    placeholders.put("metric", metricKey);
                    placeholders.put("metrics", String.join(", ",
                            module.settings().metricsDescription()));
                    module.sendTemplate(player, module.settings().unknownMetricMessage(), placeholders);
                    return;
                }
                module.openLeaderboard(player, metricKey);
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String[] args) {
                if (args.length <= 1) {
                    return module.settings().metricsDescription();
                }
                return List.of();
            }
        };
    }

    private static MelonSubCommand achievementsCommand(StatsModule module) {
        return new MelonSubCommand() {
            @Override public String name() { return "achievements"; }
            @Override public List<String> aliases() { return List.of("ach"); }
            @Override public String description() { return "Browse your achievement progress"; }
            @Override public String usage() { return "/achievements"; }
            @Override public String permission() { return "meloncore.achievements.view"; }
            @Override public boolean playerOnly() { return true; }

            @Override
            public void execute(CommandSender sender, String label, String[] args) {
                if (!(sender instanceof Player player) || !module.isActive()) {
                    return;
                }
                module.openAchievements(player);
            }
        };
    }
}
