package dev.argos.core.console.web;

import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Guards {@code /api}. Every request must carry the Console's own header: browsers do not let other sites set
 * custom headers without CORS, which the Core never allows, so this, together with the SameSite cookie, stops
 * cross-site requests. Then the session cookie decides who is asking; only the login, setup, onboarding
 * and appeal endpoints work without one.
 */
public class ConsoleRequestFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Argos-Console";
    static final String USER_ATTRIBUTE = ConsoleUser.class.getName();
    private static final Set<String> PUBLIC = Set.of("/api/auth/login", "/api/auth/code", "/api/auth/in-game",
            "/api/auth/passkey/options", "/api/auth/passkey",
            "/api/auth/in-game/status", "/api/setup/start", "/api/setup/password", "/api/setup/complete",
            "/api/appeal", "/api/appeal/enter", "/api/appeal/submit", "/api/appeal/leave",
            // Before the first Manager has an account. All but the first two need the bootstrap code entered before.
            "/api/onboarding", "/api/onboarding/enter", "/api/onboarding/servers", "/api/onboarding/servers/token",
            "/api/onboarding/servers/remove", "/api/onboarding/players", "/api/onboarding/choose",
            "/api/onboarding/password", "/api/onboarding/complete");

    private final ConsoleAuth auth;
    private final SessionCookie cookie;

    public ConsoleRequestFilter(ConsoleAuth auth, SessionCookie cookie) {
        this.auth = auth;
        this.cookie = cookie;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !path(request).startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        if (!"1".equals(request.getHeader(HEADER)) || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            error(response, HttpServletResponse.SC_FORBIDDEN, ConsoleErrors.FORBIDDEN_ORIGIN,
                    "Requests must come from the Argos Console");
            return;
        }
        Optional<String> token = cookie.read(request);
        Optional<ConsoleUser> user = token.flatMap(auth::authenticate);
        if (user.isPresent()) {
            request.setAttribute(USER_ATTRIBUTE, user.get());
        } else if (token.isPresent()) {
            cookie.clear(response);
        }
        if (user.isEmpty() && !PUBLIC.contains(path(request))) {
            error(response, HttpServletResponse.SC_UNAUTHORIZED, ConsoleErrors.UNAUTHENTICATED, "Please log in");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    /** Codes and messages here are constants, so no escaping is needed. */
    private static void error(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
