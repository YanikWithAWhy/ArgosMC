package dev.argos.core.console.web;

import dev.argos.core.CoreProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * The login cookie: HttpOnly, so scripts cannot read it, and SameSite=Strict, so other sites cannot send it.
 * Over HTTPS it is also Secure and uses the {@code __Host-} prefix, which binds it to exactly this host.
 */
@Component
public class SessionCookie {

    private final boolean secure;
    private final String name;

    SessionCookie(CoreProperties properties) {
        this.secure = properties.console().secure();
        this.name = secure ? "__Host-argos_session" : "argos_session";
    }

    public Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies).filter(cookie -> cookie.getName().equals(name)).map(Cookie::getValue)
                .filter(value -> !value.isBlank()).findFirst();
    }

    public void set(HttpServletResponse response, String token, Duration lifetime) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(token, lifetime).toString());
    }

    public void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, build("", Duration.ZERO).toString());
    }

    private ResponseCookie build(String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAge)
                .build();
    }
}
