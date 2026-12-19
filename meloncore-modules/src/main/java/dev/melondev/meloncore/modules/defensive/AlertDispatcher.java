package dev.melondev.meloncore.modules.defensive;

import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.permission.PermissionService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Rate-limited staff alert broadcaster plus audit logging. Alert deliveries are
 * scheduled on each recipient's entity thread for Folia safety.
 */
final class AlertDispatcher {

    private final ModuleContext ctx;
    private final Supplier<DefensiveSettings> settings;
    private final Set<UUID> muted;
    private final Map<String, Long> lastAlertByKey = new ConcurrentHashMap<>();

    AlertDispatcher(ModuleContext ctx, Supplier<DefensiveSettings> settings, Set<UUID> muted) {
        this.ctx = ctx;
        this.settings = settings;
        this.muted = muted;
    }

    void alert(Player subject, String check, String target, String details) {
        if (subject == null || ctx == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldown = Math.max(0L, settings.get().alertCooldownMs());
        String key = check + ":" + subject.getUniqueId();
        boolean shouldEmit;
        synchronized (lastAlertByKey) {
            Long previous = lastAlertByKey.get(key);
            if (previous != null && now - previous < cooldown) {
                shouldEmit = false;
            } else {
                lastAlertByKey.put(key, now);
                shouldEmit = true;
            }
        }
        String playerName = subject.getName() == null ? "unknown" : subject.getName();
        String safeTarget = (target == null || target.isBlank()) ? "-" : target;
        String safeDetails = (details == null || details.isBlank()) ? "-" : details;

        if (shouldEmit) {
            String message = "<#FB7185>[Defensive/<check>] <#E5E7EB><player> <#9CA3AF>triggered <#FBBF24><check> <#9CA3AF>(<target>): <#9CA3AF><details>";
            Map<String, String> placeholders = Map.of(
                    "check", check,
                    "player", playerName,
                    "target", safeTarget,
                    "details", safeDetails
            );
            PermissionService permissions = ctx.permissions();
            if (ctx.plugin() != null && ctx.messages() != null && permissions != null) {
                List<Player> online;
                try {
                    online = List.copyOf(Bukkit.getOnlinePlayers());
                } catch (RuntimeException ex) {
                    online = List.of();
                }
                for (Player staff : online) {
                    if (staff == null || muted.contains(staff.getUniqueId())) {
                        continue;
                    }
                    if (!permissions.has(staff, DefensiveModule.PERM_ALERTS)) {
                        continue;
                    }
                    Runnable deliver = () -> {
                        if (staff.isOnline() && ctx.messages() != null) {
                            ctx.messages().sendRaw(staff, message, placeholders);
                        }
                    };
                    if (ctx.scheduler() != null && ctx.plugin() != null) {
                        ctx.scheduler().runEntity(staff, deliver);
                    } else {
                        deliver.run();
                    }
                }
            }
        }

        if (shouldEmit && ctx.auditLog() != null) {
            ctx.auditLog().record(
                    subject.getUniqueId(),
                    playerName,
                    "defensive",
                    check,
                    safeTarget,
                    safeDetails
            );
        }
    }

    void prune(long nowMs) {
        long cutoff = nowMs - Math.max(60_000L, settings.get().alertCooldownMs());
        lastAlertByKey.entrySet().removeIf(entry -> entry.getValue() < cutoff);
    }

    void clearPlayer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        String suffix = ":" + playerId;
        lastAlertByKey.keySet().removeIf(key -> key.endsWith(suffix));
    }

    void clearAll() {
        lastAlertByKey.clear();
    }
}
