package dev.melondev.meloncore.modules.defensive;

/**
 * Xaero's Minimap / World Map document client-cooperative system-chat marker codes.
 * These are advisory only: compatible Xaero mods may honor them, modified or
 * non-Xaero clients can ignore them completely. MelonCore makes no anti-cheat claim here.
 */
public final class XaeroAdvisory {

    /** Enables fair-play mode (disables cave mode and entity radar) on compatible Xaero clients. */
    public static final String FAIR_PLAY_MARKER = "\u00a7f\u00a7a\u00a7i\u00a7r\u00a7x\u00a7a\u00a7e\u00a7r\u00a7o";

    /** Disables the minimap entirely on compatible Xaero clients. */
    public static final String DISABLE_MINIMAP_MARKER = "\u00a7n\u00a7o\u00a7m\u00a7i\u00a7n\u00a7i\u00a7m\u00a7a\u00a7p";

    /** Resets previously applied Xaero system message flags. */
    public static final String RESET_MARKER = "\u00a7r\u00a7e\u00a7s\u00a7e\u00a7t\u00a7x\u00a7a\u00a7e\u00a7r\u00a7o";

    private XaeroAdvisory() {}
}
