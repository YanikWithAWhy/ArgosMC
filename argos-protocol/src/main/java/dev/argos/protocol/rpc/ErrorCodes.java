package dev.argos.protocol.rpc;

/** Values of {@link dev.argos.protocol.Response#errorCode()}. Plugins translate them into messages. */
public final class ErrorCodes {

    public static final String NO_PERMISSION = "no_permission";
    public static final String UNKNOWN_PLAYER = "unknown_player";
    public static final String UNKNOWN_REASON = "unknown_reason";
    public static final String TARGET_PROTECTED = "target_protected";
    public static final String NOT_FOUND = "not_found";
    public static final String ALREADY_REVOKED = "already_revoked";
    public static final String COOLDOWN = "cooldown";
    public static final String INVALID_REQUEST = "invalid_request";
    /** Punishments are issued in the Console; in game only while the emergency mode is on. */
    public static final String CONSOLE_ONLY = "console_only";
    public static final String INTERNAL = "internal";

    /** Set by the plugin itself when the Core cannot be reached or does not answer in time. */
    public static final String UNAVAILABLE = "unavailable";
    /** Appeals are switched off in the Core. */
    public static final String APPEALS_OFF = "appeals_off";

    private ErrorCodes() {
    }
}
