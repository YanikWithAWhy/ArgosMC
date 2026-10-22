package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/** Permission and step-up checks for the controllers. The services check again; this keeps reads in line too. */
@Component
class Access {

    /** Header with the code for actions that need one every time. */
    static final String CODE_HEADER = "X-Argos-Code";

    private final ConsoleAuth auth;

    Access(ConsoleAuth auth) {
        this.auth = auth;
    }

    /** @param permission {@code null} for anything every staff member may do */
    void require(ConsoleUser user, Permission permission) {
        if (permission != null && !user.role().has(permission)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION,
                    "Your role " + user.role().name() + " does not allow this: " + permission.description());
        }
    }

    /**
     * Locking accounts and changing roles need a code with every request, not just one from the last few minutes.
     * Call it inside the action's transaction, so a refused action leaves the code unused.
     */
    void requireCode(ConsoleUser user, Permission permission, HttpServletRequest http) {
        require(user, permission);
        auth.confirm(user, http.getHeader(CODE_HEADER), http.getRemoteAddr());
    }

    /** Sensitive actions also need a code entered within the last few minutes. */
    void requireStepUp(ConsoleUser user, Permission permission) {
        require(user, permission);
        if (!auth.steppedUp(user)) {
            throw new RequestException(ConsoleErrors.STEP_UP_REQUIRED,
                    "Confirm with a code from your authenticator app to continue");
        }
    }
}
