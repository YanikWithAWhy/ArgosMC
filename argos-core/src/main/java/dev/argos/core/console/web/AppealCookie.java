package dev.argos.core.console.web;

import dev.argos.core.CoreProperties;
import org.springframework.stereotype.Component;

/** Which player proved on the appeal page that the account is theirs. Has nothing to do with the staff's logins. */
@Component
public class AppealCookie extends ConsoleCookie {

    AppealCookie(CoreProperties properties) {
        super(properties, "argos_appeal");
    }
}
