package dev.melondev.meloncore.core.audit;

import dev.melondev.meloncore.api.model.AuditEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Append-only daily staff audit logger ({@code logs/audit-YYYY-MM-DD.log}) with bounded
 * in-memory ring buffer for Staff GUI inspection and optional DiscordSRV webhook sink.
 */
public class AuditLogService implements AutoCloseable {

    private static final int MAX_RECENT = 200;

    private final Path logsDir;
    private final Logger logger;
    private final ExecutorService writerExecutor;
    private final Deque<AuditEntry> recent = new ArrayDeque<>(MAX_RECENT);
    private volatile Consumer<AuditEntry> externalSink;

    public AuditLogService(Path logsDir, Logger logger) {
        this.logsDir = Objects.requireNonNull(logsDir, "logsDir").toAbsolutePath().normalize();
        this.logger = Objects.requireNonNull(logger, "logger");
        this.writerExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "MelonCore-AuditLog");
            t.setDaemon(true);
            return t;
        });
    }

    public void setExternalSink(Consumer<AuditEntry> sink) {
        this.externalSink = sink;
    }

    public void record(UUID actorId, String actorName, String module, String action, String target, String details) {
        AuditEntry entry = new AuditEntry(
                Instant.now(),
                actorId,
                sanitize(actorName),
                sanitize(module),
                sanitize(action),
                sanitize(target),
                sanitize(details)
        );
        synchronized (recent) {
            if (recent.size() >= MAX_RECENT) {
                recent.removeFirst();
            }
            recent.addLast(entry);
        }

        String line = entry.timestamp() + " | actor=" + entry.actorName()
                + (entry.actorId() != null ? "(" + entry.actorId() + ")" : "")
                + " | module=" + entry.module()
                + " | action=" + entry.action()
                + " | target=" + entry.target()
                + " | details=" + entry.details() + "\n";

        if (writerExecutor.isShutdown()) {
            return;
        }
        try {
            writerExecutor.execute(() -> {
                try {
                    Files.createDirectories(logsDir);
                    Path file = logsDir.resolve("audit-" + LocalDate.now(ZoneOffset.UTC) + ".log");
                    Files.writeString(file, line, StandardCharsets.UTF_8,
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException ex) {
                    logger.log(Level.WARNING, "[MelonCore/Audit] Failed writing audit log entry", ex);
                }

                Consumer<AuditEntry> sink = externalSink;
                if (sink != null) {
                    try {
                        sink.accept(entry);
                    } catch (Throwable ignored) {
                        // External bridge failure must never break auditing
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Shutdown race; entry already captured in memory ring buffer
        }
    }

    public List<AuditEntry> recent(int limit) {
        int safe = Math.max(1, Math.min(limit, MAX_RECENT));
        synchronized (recent) {
            List<AuditEntry> all = new ArrayList<>(recent);
            int from = Math.max(0, all.size() - safe);
            List<AuditEntry> slice = new ArrayList<>(all.subList(from, all.size()));
            java.util.Collections.reverse(slice);
            return List.copyOf(slice);
        }
    }

    static String sanitize(String input) {
        if (input == null) {
            return "-";
        }
        String clean = input.replace('\r', ' ').replace('\n', ' ').trim();
        if (clean.length() > 256) {
            clean = clean.substring(0, 256) + "...";
        }
        return clean.isEmpty() ? "-" : clean;
    }

    @Override
    public void close() {
        writerExecutor.shutdown();
        try {
            writerExecutor.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            writerExecutor.shutdownNow();
        }
    }
}
