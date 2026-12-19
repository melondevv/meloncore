package dev.melondev.meloncore.modules;

import dev.melondev.meloncore.core.module.MelonModule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Central catalog registering all approved MelonCore gameplay, moderation, stats,
 * custom content, and defensive modules into {@code ModuleManager}.
 */
public final class ModuleCatalog {

    private ModuleCatalog() {}

    public static List<MelonModule> createDefaultModules() {
        List<MelonModule> modules = new ArrayList<>();
        // Phase 5 module implementations register here in deterministic dependency order
        return Collections.unmodifiableList(modules);
    }
}
