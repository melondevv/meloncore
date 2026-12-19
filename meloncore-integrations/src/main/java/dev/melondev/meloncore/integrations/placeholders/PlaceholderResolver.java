package dev.melondev.meloncore.integrations.placeholders;

import dev.melondev.meloncore.api.model.CombatTagSnapshot;
import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.api.service.RestrictionService;
import dev.melondev.meloncore.api.service.StatsService;
import dev.melondev.meloncore.api.service.TeleportService;
import dev.melondev.meloncore.api.service.WorldRuleService;
import dev.melondev.meloncore.core.module.ServiceRegistry;
import org.bukkit.OfflinePlayer;

import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure placeholder value resolution and formatting backed by MelonCore's
 * {@link ServiceRegistry}. Contains no third-party plugin references so it can
 * be unit-tested and reused by PlaceholderAPI and MiniPlaceholders bridges alike.
 */
public final class PlaceholderResolver {

    private final ServiceRegistry services;

    public PlaceholderResolver(ServiceRegistry services) {
        this.services = Objects.requireNonNull(services, "services");
    }

    public String resolvePapi(OfflinePlayer player, String params) {
        UUID playerId = safePlayerId(player);
        return lookup(playerId, params);
    }

    /**
     * Resolves a known placeholder key. Returns {@code null} when the key is unknown.
     */
    public String lookup(UUID playerId, String key) {
        if (key == null) {
            return null;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("_")) {
            normalized = normalized.substring(1);
        }
        return switch (normalized) {
            case "kills" -> kills(playerId);
            case "deaths" -> deaths(playerId);
            case "kdr" -> kdr(playerId);
            case "streak" -> streak(playerId);
            case "best_streak" -> bestStreak(playerId);
            case "playtime" -> playtime(playerId);
            case "in_combat" -> inCombat(playerId);
            case "combat_seconds" -> combatSeconds(playerId);
            case "homes_count" -> homesCount(playerId);
            case "vanished" -> vanished(playerId);
            case "afk" -> afk(playerId);
            case "grace_active" -> graceActive(playerId);
            case "grace_seconds" -> graceSeconds(playerId);
            case "pvp_enabled" -> pvpEnabled(playerId);
            default -> null;
        };
    }

    public String kills(UUID playerId) {
        if (playerId == null) {
            return "0";
        }
        try {
            StatsService stats = services.find(StatsService.class).orElse(null);
            if (stats == null) {
                return "0";
            }
            PlayerStatsSnapshot snapshot = stats.snapshot(playerId);
            return snapshot == null ? "0" : Long.toString(Math.max(0L, snapshot.kills()));
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public String deaths(UUID playerId) {
        if (playerId == null) {
            return "0";
        }
        try {
            StatsService stats = services.find(StatsService.class).orElse(null);
            if (stats == null) {
                return "0";
            }
            PlayerStatsSnapshot snapshot = stats.snapshot(playerId);
            return snapshot == null ? "0" : Long.toString(Math.max(0L, snapshot.deaths()));
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public String kdr(UUID playerId) {
        if (playerId == null) {
            return "0.00";
        }
        try {
            StatsService stats = services.find(StatsService.class).orElse(null);
            if (stats == null) {
                return "0.00";
            }
            PlayerStatsSnapshot snapshot = stats.snapshot(playerId);
            if (snapshot == null) {
                return "0.00";
            }
            return formatKdr(snapshot.kills(), snapshot.deaths());
        } catch (Throwable ignored) {
            return "0.00";
        }
    }

    public String streak(UUID playerId) {
        if (playerId == null) {
            return "0";
        }
        try {
            StatsService stats = services.find(StatsService.class).orElse(null);
            if (stats == null) {
                return "0";
            }
            PlayerStatsSnapshot snapshot = stats.snapshot(playerId);
            return snapshot == null ? "0" : Long.toString(Math.max(0L, snapshot.currentKillStreak()));
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public String bestStreak(UUID playerId) {
        if (playerId == null) {
            return "0";
        }
        try {
            StatsService stats = services.find(StatsService.class).orElse(null);
            if (stats == null) {
                return "0";
            }
            PlayerStatsSnapshot snapshot = stats.snapshot(playerId);
            return snapshot == null ? "0" : Long.toString(Math.max(0L, snapshot.bestKillStreak()));
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public String playtime(UUID playerId) {
        if (playerId == null) {
            return "0s";
        }
        try {
            StatsService stats = services.find(StatsService.class).orElse(null);
            if (stats == null) {
                return "0s";
            }
            PlayerStatsSnapshot snapshot = stats.snapshot(playerId);
            return snapshot == null ? "0s" : formatDuration(snapshot.playtimeSeconds());
        } catch (Throwable ignored) {
            return "0s";
        }
    }

    public String inCombat(UUID playerId) {
        if (playerId == null) {
            return "false";
        }
        try {
            CombatService combat = services.find(CombatService.class).orElse(null);
            if (combat == null) {
                return "false";
            }
            return formatBoolean(combat.isInCombat(playerId));
        } catch (Throwable ignored) {
            return "false";
        }
    }

    public String combatSeconds(UUID playerId) {
        if (playerId == null) {
            return "0";
        }
        try {
            CombatService combat = services.find(CombatService.class).orElse(null);
            if (combat == null) {
                return "0";
            }
            Optional<CombatTagSnapshot> tag = combat.getTag(playerId);
            if (tag == null || tag.isEmpty()) {
                return "0";
            }
            CombatTagSnapshot snapshot = tag.get();
            if (snapshot == null) {
                return "0";
            }
            return Long.toString(Math.max(0L, snapshot.remainingSeconds(Instant.now())));
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public String homesCount(UUID playerId) {
        if (playerId == null) {
            return "0";
        }
        try {
            TeleportService teleport = services.find(TeleportService.class).orElse(null);
            if (teleport == null) {
                return "0";
            }
            Collection<HomeRecord> homes = teleport.homes(playerId);
            return Integer.toString(homes == null ? 0 : Math.max(0, homes.size()));
        } catch (Throwable ignored) {
            return "0";
        }
    }

    public String vanished(UUID playerId) {
        if (playerId == null) {
            return "false";
        }
        try {
            ModerationService moderation = services.find(ModerationService.class).orElse(null);
            if (moderation == null) {
                return "false";
            }
            return formatBoolean(moderation.isVanished(playerId));
        } catch (Throwable ignored) {
            return "false";
        }
    }

    public String afk(UUID playerId) {
        if (playerId == null) {
            return "false";
        }
        try {
            RestrictionService restrictions = services.find(RestrictionService.class).orElse(null);
            if (restrictions == null) {
                return "false";
            }
            return formatBoolean(restrictions.isAfk(playerId));
        } catch (Throwable ignored) {
            return "false";
        }
    }

    public String graceActive(UUID playerId) {
        try {
            CombatService combat = services.find(CombatService.class).orElse(null);
            if (combat != null) {
                return formatBoolean(combat.isGraceActive());
            }
        } catch (Throwable ignored) {
            // Fall through to WorldRuleService or fallback value.
        }
        try {
            WorldRuleService rules = services.find(WorldRuleService.class).orElse(null);
            if (rules != null) {
                return formatBoolean(rules.isGracePeriodActive());
            }
        } catch (Throwable ignored) {
            // Use fallback value.
        }
        return "false";
    }

    public String graceSeconds(UUID playerId) {
        try {
            CombatService combat = services.find(CombatService.class).orElse(null);
            if (combat != null) {
                return Long.toString(Math.max(0L, combat.graceRemainingSeconds()));
            }
        } catch (Throwable ignored) {
            // Fall through to WorldRuleService or fallback value.
        }
        try {
            WorldRuleService rules = services.find(WorldRuleService.class).orElse(null);
            if (rules != null) {
                return Long.toString(Math.max(0L, rules.graceRemainingSeconds()));
            }
        } catch (Throwable ignored) {
            // Use fallback value.
        }
        return "0";
    }

    public String pvpEnabled(UUID playerId) {
        try {
            CombatService combat = services.find(CombatService.class).orElse(null);
            if (combat == null) {
                return "false";
            }
            return formatBoolean(combat.isPvpEnabled());
        } catch (Throwable ignored) {
            return "false";
        }
    }

    public static String formatKdr(long kills, long deaths) {
        long safeKills = Math.max(0L, kills);
        long safeDeaths = Math.max(0L, deaths);
        double value = safeDeaths == 0L ? (double) safeKills : (double) safeKills / (double) safeDeaths;
        return String.format(Locale.ROOT, "%.2f", value);
    }

    public static String formatDuration(long totalSeconds) {
        long remaining = Math.max(0L, totalSeconds);
        if (remaining == 0L) {
            return "0s";
        }
        long days = remaining / 86_400L;
        remaining %= 86_400L;
        long hours = remaining / 3_600L;
        remaining %= 3_600L;
        long minutes = remaining / 60L;
        long seconds = remaining % 60L;

        StringBuilder out = new StringBuilder();
        if (days > 0L) {
            appendUnit(out, days, 'd');
        }
        if (hours > 0L) {
            appendUnit(out, hours, 'h');
        }
        if (minutes > 0L) {
            appendUnit(out, minutes, 'm');
        }
        if (seconds > 0L) {
            appendUnit(out, seconds, 's');
        }
        return out.toString();
    }

    public static String formatBoolean(boolean value) {
        return value ? "true" : "false";
    }

    private static void appendUnit(StringBuilder out, long amount, char unit) {
        if (out.length() > 0) {
            out.append(' ');
        }
        out.append(amount).append(unit);
    }

    private static UUID safePlayerId(OfflinePlayer player) {
        if (player == null) {
            return null;
        }
        try {
            return player.getUniqueId();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
