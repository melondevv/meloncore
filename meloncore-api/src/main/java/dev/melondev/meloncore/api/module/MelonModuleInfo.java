package dev.melondev.meloncore.api.module;

import java.util.Objects;

/**
 * Immutable public descriptor for a MelonCore module.
 */
public record MelonModuleInfo(
        String id,
        String displayName,
        String description,
        ModuleState state
) {
    public MelonModuleInfo {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(state, "state");
    }
}
