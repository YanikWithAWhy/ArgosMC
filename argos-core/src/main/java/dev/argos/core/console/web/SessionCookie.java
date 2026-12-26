package dev.argos.core.console.web;

import dev.argos.core.CoreProperties;
import org.springframework.stereotype.Component;

/** Who is logged in. */
@Component
public class SessionCookie extends ConsoleCookie {

    SessionCookie(CoreProperties properties) {
        super(properties, "argos_session");
    }
}
