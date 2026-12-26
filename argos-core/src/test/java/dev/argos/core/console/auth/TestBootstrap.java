package dev.argos.core.console.auth;

import org.springframework.stereotype.Component;

/** The bootstrap code, which otherwise only the Core's log shows, for tests. */
@Component
public class TestBootstrap {

    private final BootstrapCode code;

    TestBootstrap(BootstrapCode code) {
        this.code = code;
    }

    /** A new code, as a restart of the Core would make one. */
    public String renew() {
        return code.renew();
    }
}
