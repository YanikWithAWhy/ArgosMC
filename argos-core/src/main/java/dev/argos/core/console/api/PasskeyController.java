package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.console.auth.Passkeys;
import dev.argos.core.console.web.SessionCookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Passkeys: logging in with one, confirming it is you with one, and adding or removing them on the account page.
 * Adding and removing needs a fresh code, since a passkey is a way into the account.
 */
@RestController
@RequestMapping("/api")
class PasskeyController {

    private final ConsoleAuth auth;
    private final SessionCookie cookie;
    private final Access access;

    PasskeyController(ConsoleAuth auth, SessionCookie cookie, Access access) {
        this.auth = auth;
        this.cookie = cookie;
        this.access = access;
    }

    record AssertionRequest(String challengeId, Passkeys.Assertion credential) {
    }

    record RegistrationRequest(String challengeId, String name, Passkeys.Attestation credential) {
    }

    @PostMapping("/auth/passkey/options")
    Map<String, Object> loginOptions(HttpServletRequest http) {
        return auth.passkeyLoginOptions(http.getRemoteAddr());
    }

    @PostMapping("/auth/passkey")
    Views.Me login(@RequestBody AssertionRequest request, HttpServletRequest http, HttpServletResponse response) {
        ConsoleAuth.LoginResult result = auth.loginWithPasskey(request.challengeId(), request.credential(),
                http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT));
        cookie.set(response, result.sessionToken(), auth.sessionLifetime());
        return AuthController.me(result.user(), auth);
    }

    /** For a fresh confirmation, either for a few minutes or with a single action. */
    @PostMapping("/auth/step-up/passkey/options")
    Map<String, Object> confirmOptions(ConsoleUser user) {
        return auth.passkeyConfirmOptions(user);
    }

    @PostMapping("/auth/step-up/passkey")
    Views.Me stepUp(ConsoleUser user, @RequestBody AssertionRequest request, HttpServletRequest http) {
        auth.stepUpWithPasskey(user, request.challengeId(), request.credential(), http.getRemoteAddr());
        return AuthController.me(user, auth, Instant.now().plus(auth.stepUpWindow()));
    }

    @GetMapping("/account/passkeys")
    List<Passkeys.Stored> list(ConsoleUser user) {
        return auth.passkeys(user);
    }

    @PostMapping("/account/passkeys/options")
    Map<String, Object> registrationOptions(ConsoleUser user) {
        access.requireStepUp(user, null);
        return auth.passkeyRegistrationOptions(user);
    }

    @PostMapping("/account/passkeys")
    List<Passkeys.Stored> add(ConsoleUser user, @RequestBody RegistrationRequest request) {
        access.requireStepUp(user, null);
        auth.addPasskey(user, request.challengeId(), request.name(), request.credential());
        return auth.passkeys(user);
    }

    @DeleteMapping("/account/passkeys/{id}")
    List<Passkeys.Stored> remove(ConsoleUser user, @PathVariable long id) {
        access.requireStepUp(user, null);
        auth.removePasskey(user, id);
        return auth.passkeys(user);
    }
}
