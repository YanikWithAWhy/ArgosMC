package dev.argos.core.console.auth;

import com.google.gson.JsonObject;
import dev.argos.core.CoreProperties;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.console.auth.ConsoleAccounts.Account;
import dev.argos.core.console.auth.ConsoleAccounts.Status;
import dev.argos.core.console.auth.ConsoleAuth.LoginResult;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.servers.Tokens;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sets up Argos from the browser, as long as no Manager has access to the Console.
 *
 * <ol>
 *   <li>The {@link BootstrapCode} from the Core's log opens a visit, which lasts a few hours and lives in memory
 *       only. It may register servers and see who has joined.</li>
 *   <li>The visitor chooses the player they are and sets up password and authenticator app. That player becomes
 *       Manager with an active account, the code is used up, and every visit ends.</li>
 *   <li>The new Manager is logged in and goes through the remaining {@link Step}s with their own rights. Which one
 *       is next is stored, so they can stop and go on later.</li>
 * </ol>
 */
@Service
public class Onboarding {

    static final String SETTING = "onboarding";
    /** Long enough to install the plugins on a few servers. The code opens another visit afterwards. */
    static final Duration VISIT_LIFETIME = Duration.ofHours(4);

    /** What is left once the first Manager is logged in, in this order. */
    public enum Step {
        TEAM,
        RULES,
        /** Nothing is left. */
        DONE
    }

    /** Someone who entered the bootstrap code. */
    public static final class Visit {

        private final Instant expiresAt;
        private volatile Chosen chosen;

        private Visit(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }

        public Instant expiresAt() {
            return expiresAt;
        }
    }

    private record Chosen(UUID player, byte[] secret) {
    }

    /** The account the visitor is about to make. */
    public record NewManager(UUID id, String name, String role, String secret, String otpauthUri) {
    }

    /** @param backupCodes shown once */
    public record Finished(LoginResult login, List<String> backupCodes) {
    }

    private final Map<String, Visit> visits = new ConcurrentHashMap<>();
    private final BootstrapCode bootstrap;
    private final ConsoleAccounts accounts;
    private final ConsoleAuth auth;
    private final LoginThrottle throttle;
    private final Passwords passwords;
    private final ConsoleKey key;
    private final BackupCodes backupCodes;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final RoleRepository roles;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final CoreProperties.Console settings;

    Onboarding(BootstrapCode bootstrap, ConsoleAccounts accounts, ConsoleAuth auth, LoginThrottle throttle,
            Passwords passwords, ConsoleKey key, BackupCodes backupCodes, PlayerDirectory players,
            StaffDirectory staff, RoleRepository roles, AuditLog audit, JdbcClient jdbc, CoreProperties properties) {
        this.bootstrap = bootstrap;
        this.accounts = accounts;
        this.auth = auth;
        this.throttle = throttle;
        this.passwords = passwords;
        this.key = key;
        this.backupCodes = backupCodes;
        this.players = players;
        this.staff = staff;
        this.roles = roles;
        this.audit = audit;
        this.jdbc = jdbc;
        this.settings = properties.console();
    }

    /** Whether the bootstrap code still opens anything: it was not used, and no Manager got access another way. */
    public boolean open() {
        return bootstrap.active() && !accounts.anyActiveOwner();
    }

    /** Whether nobody can log in at all yet, so the onboarding is the only thing to do here. */
    public boolean first() {
        return !accounts.any();
    }

    /** Where the servers' plugins find the Core. */
    public String pluginAddress() {
        return settings.pluginAddress();
    }

    public Duration visitLifetime() {
        return VISIT_LIFETIME;
    }

    /**
     * Checks the bootstrap code, without using it up. Wrong ones count against the address like wrong passwords.
     *
     * @return the visit's token for the cookie
     */
    public String enter(String code, String address) {
        if (!open()) {
            throw ended();
        }
        Instant now = Instant.now();
        auth.requireAddressNotThrottled(address, now);
        if (!bootstrap.matches(code)) {
            throttle.failedForAddress(address, now);
            throw new RequestException(ConsoleErrors.INVALID_CODE,
                    "This is not the bootstrap code. Every start of the Core makes a new one, so take the last one in its log");
        }
        visits.values().removeIf(visit -> !visit.expiresAt.isAfter(now));
        String token = Tokens.random(32);
        visits.put(Tokens.hash(token), new Visit(now.plus(VISIT_LIFETIME)));
        return token;
    }

    /** The visit behind a cookie, if it still counts. */
    public Optional<Visit> find(String token) {
        if (token == null || token.length() > 100) {
            return Optional.empty();
        }
        return Optional.ofNullable(visits.get(Tokens.hash(token)))
                .filter(visit -> visit.expiresAt.isAfter(Instant.now()) && open());
    }

    public Visit require(String token) {
        return find(token).orElseThrow(this::ended);
    }

    private RequestException ended() {
        return new RequestException(ConsoleErrors.ONBOARDING_ENDED, open()
                ? "Enter the bootstrap code again to go on"
                : "Argos is set up already. Log in to go on");
    }

    /**
     * Notes which player the visitor is. Nothing is stored and nobody gets a role before {@link #finish}, so they
     * can still choose someone else.
     */
    public NewManager choose(Visit visit, UUID id) {
        KnownPlayer player = id == null ? null : players.find(id).orElse(null);
        if (player == null) {
            throw new RequestException(ErrorCodes.UNKNOWN_PLAYER, "This player has not joined yet");
        }
        requireNoAccount(player);
        Chosen before = visit.chosen;
        // The same player again keeps the key their app may already have.
        if (before == null || !before.player().equals(id)) {
            visit.chosen = new Chosen(id, Totp.newSecret());
        }
        return chosen(visit).orElseThrow();
    }

    /** Whom the visitor chose, if they did. */
    public Optional<NewManager> chosen(Visit visit) {
        Chosen chosen = visit.chosen;
        if (chosen == null) {
            return Optional.empty();
        }
        return players.find(chosen.player()).map(player -> new NewManager(player.id(), player.name(),
                roles.owner().name(), Totp.base32(chosen.secret()),
                Totp.uri(ConsoleAuth.ISSUER, player.name(), chosen.secret())));
    }

    /** Refuses a password the account could not have; {@link #finish} checks it again. */
    public void checkPassword(Visit visit, String password) {
        passwords.validate(password, player(requireChosen(visit)).name());
    }

    /** Makes the chosen player Manager with an active account and logs them in. Uses up the bootstrap code. */
    @Transactional
    public Finished finish(Visit visit, String password, String code, String userAgent) {
        Chosen chosen = requireChosen(visit);
        KnownPlayer player = player(chosen);
        requireNoAccount(player);
        passwords.validate(password, player.name());
        long step = Totp.matchingStep(chosen.secret(), code == null ? null : code.strip(), Instant.now());
        if (step < 0) {
            throw new RequestException(ConsoleErrors.INVALID_CODE,
                    "This code is not right. Check that the time on your phone is set automatically");
        }
        Role manager = roles.owner();
        staff.assign(player.id(), manager);
        accounts.create(player.id(), passwords.hash(password), key.encrypt(Totp.base32(chosen.secret())), step,
                Status.ACTIVE, player.id());
        List<String> codes = backupCodes.regenerate(player.id());
        JsonObject role = new JsonObject();
        role.addProperty("role", manager.name());
        role.addProperty("source", "onboarding");
        audit.record(null, "staff_role_set", player.id(), role);
        JsonObject account = new JsonObject();
        account.addProperty("status", Status.ACTIVE.name());
        account.addProperty("source", "onboarding");
        audit.record(player.id(), "console_account_created", player.id(), account);
        startSteps(player.id());
        Account created = accounts.find(player.id()).orElseThrow();
        LoginResult login = auth.startSession(created, userAgent, "onboarding");
        // Last, so anything that fails before leaves the code usable, and of two visitors only one gets through.
        if (!bootstrap.spend()) {
            throw ended();
        }
        visits.clear();
        return new Finished(login, codes);
    }

    private static Chosen requireChosen(Visit visit) {
        Chosen chosen = visit.chosen;
        if (chosen == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose your player first");
        }
        return chosen;
    }

    private KnownPlayer player(Chosen chosen) {
        return players.find(chosen.player()).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player is not known any more. Choose again"));
    }

    private void requireNoAccount(KnownPlayer player) {
        if (accounts.exists(player.id())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, player.name() + " has a Console account already. "
                    + "Delete it with --reset-console=" + player.name() + " on the Core's command line first");
        }
    }

    // The steps after the first login

    /** The step to go on with; {@link Step#DONE} also when Argos was set up without the onboarding. */
    public Step next() {
        return jdbc.sql("SELECT value ->> 'next' FROM core_settings WHERE key = ?").param(SETTING).query(String.class)
                .optional()
                .flatMap(name -> Arrays.stream(Step.values()).filter(step -> step.name().equals(name)).findFirst())
                .orElse(Step.DONE);
    }

    @Transactional
    public void next(UUID actor, Step step) {
        jdbc.sql("UPDATE core_settings SET value = ?::jsonb, updated_by = ?, updated_at = now() WHERE key = ?")
                .params(value(step), actor, SETTING)
                .update();
    }

    /** A network that went through the steps once does not start over when it gets a new first Manager. */
    private void startSteps(UUID actor) {
        jdbc.sql("""
                INSERT INTO core_settings (key, value, updated_by) VALUES (?, ?::jsonb, ?) ON CONFLICT (key) DO NOTHING
                """)
                .params(SETTING, value(Step.TEAM), actor)
                .update();
    }

    private static String value(Step step) {
        JsonObject value = new JsonObject();
        value.addProperty("next", step.name());
        return value.toString();
    }
}
