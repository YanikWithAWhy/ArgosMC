package dev.argos.common;

/** A request to the Core failed; {@link #code()} says why, see {@link dev.argos.protocol.rpc.ErrorCodes}. */
public class CoreRequestException extends RuntimeException {

    private final String code;

    public CoreRequestException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
