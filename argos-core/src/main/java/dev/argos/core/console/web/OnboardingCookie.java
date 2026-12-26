package dev.argos.core.console.web;

import dev.argos.core.CoreProperties;
import org.springframework.stereotype.Component;

/** Who entered the bootstrap code, until the first Manager has an account. */
@Component
public class OnboardingCookie extends ConsoleCookie {

    OnboardingCookie(CoreProperties properties) {
        super(properties, "argos_onboarding");
    }
}
