package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The user's own account: password, backup codes, sessions, and how the Console looks. */
@RestController
@RequestMapping("/api/account")
class AccountController {

    /** {@code system} follows the browser's light or dark setting with Argos' own two. */
    static final Set<String> THEMES = Set.of("system", "light", "dark", "lighter", "solarized", "oceanic", "palenight",
            "deep-ocean", "darker");
    /** The Console has a light and a dark shade of each, both readable on its backgrounds. */
    static final Set<String> ACCENTS = Set.of("peacock", "blue", "indigo", "violet", "plum", "moss", "graphite");

    private final ConsoleAuth auth;
    private final Access access;
    private final JdbcClient jdbc;

    AccountController(ConsoleAuth auth, Access access, JdbcClient jdbc) {
        this.auth = auth;
        this.access = access;
        this.jdbc = jdbc;
    }

    /**
     * @param highContrast stronger text and lines
     * @param compact less room between things, so more fits on the screen
     * @param reduceMotion no animations, whatever the system says
     */
    record Appearance(String theme, String accent, boolean highContrast, boolean compact, boolean reduceMotion) {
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

    @GetMapping("/appearance")
    Appearance appearance(ConsoleUser user) {
        return jdbc.sql("""
                SELECT theme, accent, high_contrast, compact, reduce_motion FROM console_accounts WHERE staff_uuid = ?
                """)
                .param(user.id())
                .query((rs, row) -> new Appearance(rs.getString("theme"), rs.getString("accent"),
                        rs.getBoolean("high_contrast"), rs.getBoolean("compact"), rs.getBoolean("reduce_motion")))
                .optional()
                .orElse(new Appearance("system", "peacock", false, false, false));
    }

    @PutMapping("/appearance")
    Appearance appearance(ConsoleUser user, @RequestBody Appearance appearance) {
        if (appearance == null || !THEMES.contains(appearance.theme()) || !ACCENTS.contains(appearance.accent())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Pick one of the themes and accent colours offered");
        }
        jdbc.sql("""
                UPDATE console_accounts SET theme = ?, accent = ?, high_contrast = ?, compact = ?, reduce_motion = ?
                WHERE staff_uuid = ?
                """)
                .params(appearance.theme(), appearance.accent(), appearance.highContrast(), appearance.compact(),
                        appearance.reduceMotion(), user.id())
                .update();
        return appearance;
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
