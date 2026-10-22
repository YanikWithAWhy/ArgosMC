package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The user's own account: password, backup codes, sessions. */
@RestController
@RequestMapping("/api/account")
class AccountController {

    private final ConsoleAuth auth;
    private final Access access;

    AccountController(ConsoleAuth auth, Access access) {
        this.auth = auth;
        this.access = access;
    }

    record PasswordChange(String current, String next) {
    }

    record BackupCodes(List<String> codes) {
    }

    record Ended(int sessions) {
    }

    @GetMapping
    Views.AccountView account(ConsoleUser user) {
        List<Views.SessionView> sessions = auth.sessions(user).stream()
                .map(session -> new Views.SessionView(session.id(), session.createdAt(), session.lastSeenAt(),
                        session.expiresAt(), session.userAgent(), session.tokenHash().equals(user.session().tokenHash())))
                .toList();
        return new Views.AccountView(user.id(), user.name(), user.role().name(), auth.remainingBackupCodes(user.id()),
                AuthController.me(user, auth).stepUpUntil(), sessions);
    }

    @PostMapping("/password")
    void password(ConsoleUser user, @RequestBody PasswordChange change) {
        auth.changePassword(user, change.current(), change.next());
    }

    @PostMapping("/backup-codes")
    BackupCodes backupCodes(ConsoleUser user) {
        access.requireStepUp(user, null);
        return new BackupCodes(auth.newBackupCodes(user));
    }

    @PostMapping("/sessions/end-others")
    Ended endOthers(ConsoleUser user) {
        return new Ended(auth.logoutOthers(user));
    }

    @DeleteMapping("/sessions/{id}")
    void endSession(ConsoleUser user, @PathVariable String id) {
        if (!auth.endSession(user, id)) {
            throw new RequestException(ErrorCodes.NOT_FOUND, "There is no such session");
        }
    }
}
