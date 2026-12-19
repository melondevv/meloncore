package dev.melondev.meloncore.integrations.protocollib;

/**
 * Immutable snapshot of optional ProtocolLib availability exposed through
 * {@code ServiceRegistry}. Absent or disabled integrations report
 * {@code available=false} with a descriptive version label.
 */
public record ProtocolLibStatus(boolean available, String version) {

    public ProtocolLibStatus {
        if (version == null || version.isBlank()) {
            version = available ? "unknown" : "not-installed";
        }
    }
}
