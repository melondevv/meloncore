package dev.melondev.meloncore.core.audit;

import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.core.command.CooldownTracker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class AuditAndCooldownTest {

    @Test
    void auditLogSanitizesNewlinesAndReturnsMostRecentFirst(@TempDir Path tempDir) {
        try (AuditLogService audit = new AuditLogService(tempDir.resolve("logs"), Logger.getLogger("test"))) {
            UUID actor = UUID.randomUUID();
            audit.record(actor, "Admin\nInjected", "mod", "ban", "BadPlayer", "line1\r\nline2");
            audit.record(actor, "Admin", "kits", "reset", "Player2", "ok");

            List<AuditEntry> recent = audit.recent(5);
            assertEquals(2, recent.size());
            assertEquals("reset", recent.get(0).action());
            assertFalse(recent.get(1).actorName().contains("\n"));
            assertFalse(recent.get(1).details().contains("\r"));
        }
    }

    @Test
    void cooldownTrackerExpiresAndClearsOnQuit() {
        CooldownTracker tracker = new CooldownTracker();
        UUID player = UUID.randomUUID();
        tracker.put("rtp", player, Duration.ofSeconds(30));
        assertTrue(tracker.isOnCooldown("rtp", player));
        assertTrue(tracker.remaining("rtp", player).toSeconds() > 0);

        tracker.clearAllForPlayer(player);
        assertFalse(tracker.isOnCooldown("rtp", player));
    }
}
