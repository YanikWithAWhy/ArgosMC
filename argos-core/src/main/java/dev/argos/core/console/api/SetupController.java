package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.SetupDone;
import dev.argos.core.console.auth.ConsoleAuth.SetupStart;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The page behind the link from {@code /console setup}. The token travels in the body, never in a URL. */
@RestController
@RequestMapping("/api/setup")
class SetupController {

    private final ConsoleAuth auth;

    SetupController(ConsoleAuth auth) {
        this.auth = auth;
    }

    record StartRequest(String token) {
    }

    record CompleteRequest(String token, String password, String code, String bootstrapCode) {
    }

    @PostMapping("/start")
    SetupStart start(@RequestBody StartRequest request) {
        return auth.startSetup(request.token());
    }

    @PostMapping("/complete")
    SetupDone complete(@RequestBody CompleteRequest request) {
        return auth.completeSetup(request.token(), request.password(), request.code(), request.bootstrapCode());
    }
}
