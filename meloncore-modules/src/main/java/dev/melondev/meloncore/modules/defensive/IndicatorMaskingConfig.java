package dev.melondev.meloncore.modules.defensive;

/**
 * Optional service contract registered in {@code ServiceRegistry} so the isolated
 * ProtocolLib integration bridge can mask enemy health, absorption and equipment
 * indicator metadata without making ProtocolLib (or any protocol library) mandatory
 * for MelonCore.
 */
public interface IndicatorMaskingConfig {

    /** Whether the Anti-ESP feature is enabled at all. */
    boolean enabled();

    /** Whether health indicators should be stripped by an optional packet bridge. */
    boolean maskHealth();

    /** Whether absorption indicators should be stripped by an optional packet bridge. */
    boolean maskAbsorption();

    /** Whether equipment metadata should be stripped by an optional packet bridge. */
    boolean maskEquipment();

    /**
     * Whether a given player has an explicit Anti-ESP bypass and should never have
     * their indicators masked for other viewers.
     */
    boolean isExempt(java.util.UUID playerId);
}
