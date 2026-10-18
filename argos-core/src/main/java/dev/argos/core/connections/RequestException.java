package dev.argos.core.connections;

/** Ends a request with an error the plugin shows to the player. */
public class RequestException extends RuntimeException {

    private final String code;

    /**
     * @param code one of {@link dev.argos.protocol.rpc.ErrorCodes}
     * @param message English text, used when the plugin has no translation for the code
     */
    public RequestException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
