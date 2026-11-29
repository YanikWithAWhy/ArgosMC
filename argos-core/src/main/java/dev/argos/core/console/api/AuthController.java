package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.console.auth.ConsoleAuth.LoginResult;
import dev.argos.core.console.auth.ConsoleAuth.LoginStart;
import dev.argos.core.console.web.SessionCookie;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class AuthController {

    private final ConsoleAuth auth;
    private final SessionCookie cookie;

    AuthController(ConsoleAuth auth, SessionCookie cookie) {
        this.auth = auth;
        this.cookie = cookie;
    }

    record LoginRequest(String name, String password) {
    }

    record CodeRequest(String challenge, String code) {
    }

    record ChallengeRequest(String challenge) {
    }

    record InGameStarted(int number) {
    }

    record InGameStatus(boolean done, Views.Me me) {
    }

    record StepUpRequest(String code) {
    }

    @PostMapping("/auth/login")
    LoginStart login(@RequestBody LoginRequest request, HttpServletRequest http) {
        return auth.login(request.name(), request.password(), http.getRemoteAddr());
    }

    @PostMapping("/auth/code")
    Views.Me code(@RequestBody CodeRequest request, HttpServletRequest http, HttpServletResponse response) {
        LoginResult result = auth.verifyCode(request.challenge(), request.code(), http.getRemoteAddr(), userAgent(http));
        cookie.set(response, result.sessionToken(), auth.sessionLifetime());
        return me(result.user(), auth);
    }

    @PostMapping("/auth/in-game")
    InGameStarted inGame(@RequestBody ChallengeRequest request) {
        return new InGameStarted(auth.startInGameConfirmation(request.challenge()));
    }

    /** Polled by the login page while the player looks for the number in game. */
    @PostMapping("/auth/in-game/status")
    InGameStatus inGameStatus(@RequestBody ChallengeRequest request, HttpServletRequest http,
            HttpServletResponse response) {
        Optional<LoginResult> result = auth.pollInGameConfirmation(request.challenge(), userAgent(http));
        if (result.isEmpty()) {
            return new InGameStatus(false, null);
        }
        cookie.set(response, result.get().sessionToken(), auth.sessionLifetime());
        return new InGameStatus(true, me(result.get().user(), auth));
    }

    @PostMapping("/auth/logout")
    void logout(ConsoleUser user, HttpServletResponse response) {
        auth.logout(user);
        cookie.clear(response);
    }

    @PostMapping("/auth/step-up")
    Views.Me stepUp(ConsoleUser user, @RequestBody StepUpRequest request, HttpServletRequest http) {
        auth.stepUp(user, request.code(), http.getRemoteAddr());
        return me(user, Instant.now().plus(auth.stepUpWindow()),
                user.session().expiresAt());
    }

    @GetMapping("/me")
    Views.Me me(ConsoleUser user) {
        return me(user, auth);
    }

    static Views.Me me(ConsoleUser user, ConsoleAuth auth) {
        Instant stepUpUntil = auth.steppedUp(user) ? user.session().stepUpAt().plus(auth.stepUpWindow()) : null;
        return me(user, stepUpUntil, user.session().expiresAt());
    }

    /** Right after a fresh confirmation, which the user object does not know of yet. */
    static Views.Me me(ConsoleUser user, ConsoleAuth auth, Instant stepUpUntil) {
        return me(user, stepUpUntil, user.session().expiresAt());
    }

    private static Views.Me me(ConsoleUser user, Instant stepUpUntil, Instant sessionExpiresAt) {
        Role role = user.role();
        return new Views.Me(user.id(), user.name(), role.name(), role.rank(), role.owner(),
                role.effectivePermissions().stream().map(Permission::key).sorted().toList(), role.rules(),
                stepUpUntil, sessionExpiresAt);
    }

    private static String userAgent(HttpServletRequest request) {
        return request.getHeader(HttpHeaders.USER_AGENT);
    }
}
