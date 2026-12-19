package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Folia region-scheduled altar ritual controller. All ingredient consumption happens before
 * a session starts; cancellation always transitions the session state exactly once and refunds
 * the consumed ingredients when requested.
 */
public class RitualManager {

    @FunctionalInterface
    public interface RefundHandler {
        void refund(UUID playerId, Map<Material, Integer> items, Location location);
    }

    @FunctionalInterface
    public interface CompletionHandler {
        void complete(AltarDefinition altar, UUID playerId, Location location);
    }

    @FunctionalInterface
    public interface ParticleRenderer {
        void render(Location location, Color color, double progress);
    }

    private static final class ActiveRitual {
        private final AltarDefinition altar;
        private final RitualSession session;
        private final Location location;
        private final Color color;
        private volatile ScheduledHandle handle;

        private ActiveRitual(AltarDefinition altar, RitualSession session, Location location, Color color) {
            this.altar = altar;
            this.session = session;
            this.location = location.clone();
            this.color = color;
        }
    }

    private final PlatformScheduler scheduler;
    private final RefundHandler refundHandler;
    private final CompletionHandler completionHandler;
    private final ParticleRenderer particleRenderer;
    private final Map<String, ActiveRitual> active = new ConcurrentHashMap<>();
    private volatile int particleIntervalTicks;

    public RitualManager(
            PlatformScheduler scheduler,
            int particleIntervalTicks,
            RefundHandler refundHandler,
            CompletionHandler completionHandler,
            ParticleRenderer particleRenderer
    ) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.refundHandler = Objects.requireNonNull(refundHandler, "refundHandler");
        this.completionHandler = Objects.requireNonNull(completionHandler, "completionHandler");
        this.particleRenderer = Objects.requireNonNull(particleRenderer, "particleRenderer");
        this.particleIntervalTicks = Math.max(1, particleIntervalTicks);
    }

    public void setParticleIntervalTicks(int ticks) {
        this.particleIntervalTicks = Math.max(1, ticks);
    }

    public int particleIntervalTicks() {
        return particleIntervalTicks;
    }

    /**
     * Starts a ritual if no ritual is already running at the altar. Returns the new session or
     * {@code null} when the altar is occupied.
     */
    public synchronized RitualSession start(UUID playerId, AltarDefinition altar, Location location, Map<Material, Integer> consumed) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(altar, "altar");
        Objects.requireNonNull(location, "location");
        if (active.containsKey(altar.id())) {
            return null;
        }
        int totalTicks = Math.max(1, altar.durationSeconds() * 20);
        int interval = Math.max(1, Math.min(particleIntervalTicks, totalTicks));
        RitualSession session = new RitualSession(altar.id(), playerId, totalTicks, interval, consumed);
        ActiveRitual entry = new ActiveRitual(altar, session, location, parseColor(altar.particleColor()));
        active.put(altar.id(), entry);
        scheduleNext(entry, interval);
        return session;
    }

    private void scheduleNext(ActiveRitual entry, long delayTicks) {
        try {
            ScheduledHandle handle = scheduler.runRegionDelayed(entry.location, () -> tick(entry), delayTicks);
            entry.handle = handle;
        } catch (RuntimeException ex) {
            // Region unavailable (world unloaded / shutdown): abort and refund consumed ingredients.
            if (active.remove(entry.altar.id(), entry) && entry.session.cancel()) {
                refundHandler.refund(entry.session.playerId(), entry.session.consumed(), entry.location.clone());
            }
        }
    }

    private void tick(ActiveRitual entry) {
        if (active.get(entry.altar.id()) != entry) {
            return;
        }
        RitualSession.State state = entry.session.advance();
        if (state == RitualSession.State.COMPLETED) {
            active.remove(entry.altar.id(), entry);
            completionHandler.complete(entry.altar, entry.session.playerId(), entry.location.clone());
            return;
        }
        if (state != RitualSession.State.RUNNING) {
            active.remove(entry.altar.id(), entry);
            return;
        }
        particleRenderer.render(entry.location.clone(), entry.color, entry.session.progress());
        scheduleNext(entry, entry.session.intervalTicks());
    }

    public synchronized boolean cancel(String altarId, String reason, boolean refund) {
        if (altarId == null) {
            return false;
        }
        ActiveRitual entry = active.get(altarId.toLowerCase(Locale.ROOT));
        if (entry == null) {
            entry = active.get(altarId);
        }
        if (entry == null) {
            return false;
        }
        return cancelEntry(entry, refund);
    }

    public synchronized int cancelForPlayer(UUID playerId, String reason, boolean refund) {
        if (playerId == null) {
            return 0;
        }
        int count = 0;
        for (ActiveRitual entry : new ArrayList<>(active.values())) {
            if (entry.session.playerId().equals(playerId) && cancelEntry(entry, refund)) {
                count++;
            }
        }
        return count;
    }

    public synchronized int cancelAll(String reason, boolean refund) {
        int count = 0;
        for (ActiveRitual entry : new ArrayList<>(active.values())) {
            if (cancelEntry(entry, refund)) {
                count++;
            }
        }
        return count;
    }

    private boolean cancelEntry(ActiveRitual entry, boolean refund) {
        if (!active.remove(entry.altar.id(), entry)) {
            return false;
        }
        ScheduledHandle handle = entry.handle;
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // Best-effort task cancellation
            }
        }
        boolean transitioned = entry.session.cancel();
        if (transitioned && refund) {
            refundHandler.refund(entry.session.playerId(), entry.session.consumed(), entry.location.clone());
        }
        return transitioned;
    }

    public boolean isActive(String altarId) {
        return altarId != null && active.containsKey(altarId);
    }

    public RitualSession activeSession(String altarId) {
        ActiveRitual entry = altarId == null ? null : active.get(altarId);
        return entry == null ? null : entry.session;
    }

    public boolean hasActiveForPlayer(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        for (ActiveRitual entry : active.values()) {
            if (entry.session.playerId().equals(playerId)) {
                return true;
            }
        }
        return false;
    }

    public List<String> activeAltarIds() {
        return List.copyOf(active.keySet());
    }

    public int activeCount() {
        return active.size();
    }

    public static Color parseColor(String raw) {
        if (raw == null || raw.isBlank()) {
            return Color.fromRGB(0x5CE65C);
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("#")) {
            try {
                int rgb = Integer.parseInt(trimmed.substring(1), 16);
                return Color.fromRGB(rgb & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
                return Color.fromRGB(0x5CE65C);
            }
        }
        if (trimmed.matches("^(?i)(0x)?[0-9a-f]{6}$")) {
            try {
                String hex = trimmed.toLowerCase(Locale.ROOT).startsWith("0x") ? trimmed.substring(2) : trimmed;
                return Color.fromRGB(Integer.parseInt(hex, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
                return Color.fromRGB(0x5CE65C);
            }
        }
        return switch (trimmed.toUpperCase(Locale.ROOT)) {
            case "RED" -> Color.RED;
            case "GREEN" -> Color.GREEN;
            case "LIME" -> Color.LIME;
            case "AQUA", "CYAN" -> Color.AQUA;
            case "YELLOW" -> Color.YELLOW;
            case "ORANGE" -> Color.ORANGE;
            case "PURPLE" -> Color.PURPLE;
            case "FUCHSIA", "MAGENTA", "PINK" -> Color.FUCHSIA;
            case "WHITE" -> Color.WHITE;
            case "BLACK" -> Color.BLACK;
            case "BLUE" -> Color.BLUE;
            case "GRAY", "GREY" -> Color.GRAY;
            case "SILVER" -> Color.SILVER;
            case "MAROON" -> Color.MAROON;
            case "NAVY" -> Color.NAVY;
            case "TEAL" -> Color.TEAL;
            case "OLIVE" -> Color.OLIVE;
            default -> Color.fromRGB(0x5CE65C);
        };
    }
}
