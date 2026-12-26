package dev.argos.core.console;

/** Error codes of the Console API, next to those in {@link dev.argos.protocol.rpc.ErrorCodes}. */
public final class ConsoleErrors {

    /** Not logged in, or the login expired. */
    public static final String UNAUTHENTICATED = "unauthenticated";
    /** The action needs a fresh code first. */
    public static final String STEP_UP_REQUIRED = "step_up_required";
    /** The action needs a code with the request itself, every time; see {@code X-Argos-Code}. */
    public static final String CODE_REQUIRED = "code_required";
    /** The request did not come from the Console itself. */
    public static final String FORBIDDEN_ORIGIN = "forbidden_origin";
    public static final String THROTTLED = "throttled";
    public static final String INVALID_CODE = "invalid_code";
    public static final String ACCOUNT_PENDING = "account_pending";
    public static final String ACCOUNT_LOCKED = "account_locked";
    /** Roles come from permission nodes and this staff member's role was not confirmed in game lately. */
    public static final String CONFIRM_IN_GAME = "confirm_in_game";

    /** The visit to the onboarding is over: it took too long, or a Manager has access by now. */
    public static final String ONBOARDING_ENDED = "onboarding_ended";

    private ConsoleErrors() {
    }
}
