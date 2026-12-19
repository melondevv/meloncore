package dev.melondev.meloncore.modules.defensive;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only auditor for Paper's native Anti-Xray settings in
 * {@code config/paper-world-defaults.yml}. It never writes, renames, quarantines
 * or modifies any server configuration file, and never triggers restarts.
 */
public final class PaperAntiXrayAuditor {

    public record Report(
            String relativePath,
            boolean filePresent,
            boolean readable,
            boolean antiXrayEnabled,
            int engineMode,
            int hiddenBlockCount,
            int replacementBlockCount,
            List<String> recommendations
    ) {
        public String summary() {
            if (!filePresent) {
                return "not-found:" + relativePath;
            }
            if (!readable) {
                return "unreadable:" + relativePath;
            }
            return "enabled=" + antiXrayEnabled + ",engine-mode=" + engineMode;
        }
    }

    public Report audit(Path serverRoot, String relativePath) {
        String safeRelative = (relativePath == null || relativePath.isBlank())
                ? DefensiveSettings.DEFAULT_WORLD_DEFAULTS_PATH
                : relativePath.trim();
        Path root = (serverRoot == null ? Path.of(".") : serverRoot).toAbsolutePath().normalize();
        Path file;
        try {
            file = root.resolve(safeRelative).normalize();
        } catch (RuntimeException ex) {
            return unreadableReport(safeRelative, "Invalid path configured for Paper world defaults.");
        }
        if (!file.startsWith(root)) {
            return unreadableReport(safeRelative, "Configured path escapes the server root; refusing to read it.");
        }
        if (!Files.isRegularFile(file)) {
            List<String> recs = new ArrayList<>();
            recs.add("Paper world defaults not found at " + safeRelative + ". Verify the server root or set anti-xray.world-defaults-path.");
            recs.add("Enable Paper's native Anti-Xray (engine-mode 2) in config/paper-world-defaults.yml, then restart the server manually.");
            return new Report(safeRelative, false, false, false, 0, 0, 0, List.copyOf(recs));
        }

        String raw;
        try {
            raw = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return unreadableReport(safeRelative, "Could not read " + safeRelative + ": " + ex.getClass().getSimpleName());
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(raw);
        } catch (Exception ex) {
            return unreadableReport(safeRelative, "Could not parse " + safeRelative + " as YAML; file was NOT modified.");
        }

        boolean enabled = yaml.getBoolean("anti-xray.enabled", false);
        int engineMode = yaml.getInt("anti-xray.engine-mode", 0);
        int hiddenBlocks = nonBlankListSize(yaml, "anti-xray.hidden-blocks");
        int replacementBlocks = nonBlankListSize(yaml, "anti-xray.replacement-blocks");

        List<String> recs = new ArrayList<>();
        if (!enabled) {
            recs.add("Paper Anti-Xray is DISABLED in " + safeRelative + ". Set anti-xray.enabled: true and engine-mode: 2.");
        } else if (engineMode == 1) {
            recs.add("Paper Anti-Xray is enabled with engine-mode 1 (ore obfuscation only). Consider engine-mode 2 (obfuscation with hidden blocks).");
        } else if (engineMode == 2) {
            recs.add("Paper Anti-Xray is enabled with engine-mode 2 (recommended obfuscation mode).");
        } else {
            recs.add("Paper Anti-Xray is enabled but engine-mode is " + engineMode + " (expected 1 or 2). Review " + safeRelative + ".");
        }
        if (enabled && hiddenBlocks == 0) {
            recs.add("anti-xray.hidden-blocks is empty; add real block types so engine-mode 2 has hidden blocks to obfuscate.");
        }
        if (enabled && replacementBlocks == 0) {
            recs.add("anti-xray.replacement-blocks is empty; add replacement block types for obfuscation.");
        }
        if (!enabled || engineMode <= 0) {
            recs.add("MelonCore only audits Paper's native Anti-Xray; it never injects Netty codecs or edits server files.");
        }
        recs.add("Per-world paper-world.yml files may override these defaults; verify each world manually.");

        return new Report(safeRelative, true, true, enabled, engineMode, hiddenBlocks, replacementBlocks, List.copyOf(recs));
    }

    public Report audit(Path serverRoot) {
        return audit(serverRoot, DefensiveSettings.DEFAULT_WORLD_DEFAULTS_PATH);
    }

    private static Report unreadableReport(String relativePath, String recommendation) {
        return new Report(relativePath, true, false, false, 0, 0, 0, List.of(recommendation));
    }

    private static int nonBlankListSize(YamlConfiguration yaml, String path) {
        Object raw = yaml.get(path);
        if (!(raw instanceof List<?> list)) {
            return 0;
        }
        int count = 0;
        for (Object item : list) {
            if (item != null && !item.toString().isBlank()) {
                count++;
            }
        }
        return count;
    }
}
