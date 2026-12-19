package dev.melondev.meloncore.core.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Automatic zip backup creation, pruning, and safe restoration into {@code plugins/MelonCore/backups/}.
 */
public class BackupManager {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final Path dataRoot;
    private final Path backupDir;
    private final Logger logger;
    private volatile int maxBackups;

    public BackupManager(Path dataRoot, Logger logger, int maxBackups) {
        this.dataRoot = Objects.requireNonNull(dataRoot, "dataRoot").toAbsolutePath().normalize();
        this.backupDir = this.dataRoot.resolve("backups");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.maxBackups = Math.max(1, maxBackups);
    }

    public void setMaxBackups(int maxBackups) {
        this.maxBackups = Math.max(1, maxBackups);
    }

    public Path createBackup(String reasonTag) throws IOException {
        Files.createDirectories(backupDir);
        String safeTag = reasonTag == null ? "manual" : reasonTag.replaceAll("[^a-zA-Z0-9_-]", "_");
        Path zipPath = backupDir.resolve("backup-" + TS.format(Instant.now()) + "-" + safeTag + ".zip");

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipPath));
             Stream<Path> walk = Files.walk(dataRoot)) {
            List<Path> files = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> !p.startsWith(backupDir))
                    .filter(p -> !p.getFileName().toString().endsWith(".tmp"))
                    .toList();
            for (Path file : files) {
                String entryName = dataRoot.relativize(file).toString().replace('\\', '/');
                zos.putNextEntry(new ZipEntry(entryName));
                Files.copy(file, zos);
                zos.closeEntry();
            }
        }

        pruneOldBackups();
        logger.info("[MelonCore/Backup] Created backup: " + zipPath.getFileName());
        return zipPath;
    }

    public List<Path> listBackups() throws IOException {
        if (!Files.exists(backupDir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(backupDir)) {
            return stream
                    .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".zip"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString(), Comparator.reverseOrder()))
                    .toList();
        }
    }

    /**
     * Restores a backup zip safely, guarding strictly against zip-slip path traversal
     * and creating a pre-restore safety snapshot first.
     */
    public void restoreBackup(Path backupZip) throws IOException {
        Objects.requireNonNull(backupZip, "backupZip");
        Path resolvedZip = backupZip.toAbsolutePath().normalize();
        if (!resolvedZip.startsWith(backupDir) || !Files.isRegularFile(resolvedZip)) {
            throw new IllegalArgumentException("Invalid backup archive path: " + backupZip);
        }

        createBackup("pre-restore");

        try (InputStream is = Files.newInputStream(resolvedZip);
             ZipInputStream zis = new ZipInputStream(is)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                Path dest = dataRoot.resolve(entry.getName()).normalize();
                if (!dest.startsWith(dataRoot) || dest.startsWith(backupDir)) {
                    throw new SecurityException("Blocked unsafe zip entry path traversal: " + entry.getName());
                }
                if (dest.getParent() != null) {
                    Files.createDirectories(dest.getParent());
                }
                byte[] bytes = zis.readAllBytes();
                Files.write(dest, bytes);
                zis.closeEntry();
            }
        }
        logger.info("[MelonCore/Backup] Restored backup: " + resolvedZip.getFileName());
    }

    private void pruneOldBackups() throws IOException {
        List<Path> backups = listBackups();
        for (int i = maxBackups; i < backups.size(); i++) {
            Files.deleteIfExists(backups.get(i));
        }
    }
}
