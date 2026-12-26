package dev.argos.core.console.auth;

import dev.argos.core.inbox.Inbox;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.CoreProperties;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.console.auth.ConsoleAccounts.Account;
import dev.argos.core.console.auth.ConsoleAccounts.Status;
import dev.argos.core.console.auth.ConsoleSessions.Session;
import dev.argos.core.console.auth.LoginChallenges.Challenge;
import dev.argos.core.console.auth.SetupTokens.SetupToken;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleSync;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.ConsoleConfirmPrompt;
import dev.argos.protocol.rpc.ConsoleSetupResult;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.Topics;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Console accounts from setup to logout.
 *
 * <ul>
 *   <li>Setup: a staff member runs {@code /console setup} in game and opens the one-time link. They choose a
 *       password and scan a TOTP secret. The account then waits for a Manager's approval, so a broken
 *       permission plugin never gives anyone Console access.</li>
 *   <li>Login: name and password, then a TOTP code, a backup code, or a click on the right number in game.</li>
 *   <li>Sensitive actions need a fresh code (step-up). Accounts stop working when their owner loses the staff
 *       role, or lacks {@code argos.console.access} on a server they join.</li>
 * </ul>
 */
@Service
public class ConsoleAuth {

    public static final String ISSUER = "Argos";

    private final ConsoleAccounts accounts;
    private final ConsoleSessions sessions;
    private final SetupTokens setupTokens;
    private final BackupCodes backupCodes;
    private final ConsoleKey key;
    private final Passwords passwords;
    private final LoginThrottle throttle;
    private final LoginChallenges challenges;
    private final BootstrapCode bootstrap;
    private final StaffDirectory staff;
    private final PlayerDirectory players;
    private final OnlinePlayers online;
    private final ConnectionRegistry connections;
    private final StaffAlerts alerts;
    private final AuditLog audit;
    private final RoleSync roleSync;
    private final Passkeys passkeys;
    private final CoreProperties.Console settings;
    private final Inbox inbox;

    ConsoleAuth(ConsoleAccounts accounts, ConsoleSessions sessions, SetupTokens setupTokens, BackupCodes backupCodes,
            ConsoleKey key, Passwords passwords, LoginThrottle throttle, LoginChallenges challenges,
            BootstrapCode bootstrap, StaffDirectory staff, PlayerDirectory players, OnlinePlayers online,
            ConnectionRegistry connections, StaffAlerts alerts, AuditLog audit, CoreProperties properties,
            RoleSync roleSync, Passkeys passkeys, Inbox inbox) {
        this.inbox = inbox;
        this.roleSync = roleSync;
        this.passkeys = passkeys;
        this.accounts = accounts;
        this.sessions = sessions;
        this.setupTokens = setupTokens;
        this.backupCodes = backupCodes;
        this.key = key;
        this.passwords = passwords;
        this.throttle = throttle;
        this.challenges = challenges;
        this.bootstrap = bootstrap;
        this.staff = staff;
        this.players = players;
        this.online = online;
        this.connections = connections;
        this.alerts = alerts;
        this.audit = audit;
        this.settings = properties.console();
    }

    /** How a passkey travels as the code of an action that needs one every time. */
    public static final String PASSKEY_PREFIX = "passkey:";

    /** Someone logged in, as the API sees them on every request. */
    public record ConsoleUser(UUID id, String name, Role role, Session session) {
    }

    public record SetupStart(UUID id, String name, String role, String secret, String otpauthUri,
            boolean bootstrapCodeAccepted, Instant expiresAt) {
    }

    public record SetupDone(Status status, List<String> backupCodes) {
    }

    /** @param inGameConfirmation whether the player is online, so they can confirm in game */
    public record LoginStart(String challenge, boolean inGameConfirmation) {
    }

    public record LoginResult(String sessionToken, ConsoleUser user) {
    }

    // Setup

    /** From {@code /console setup}: a one-time link for a staff member without an account. */
    @Transactional
    public ConsoleSetupResult setupLink(UUID actor) {
        staff.requireStaff(actor);
        if (accounts.exists(actor)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "You have a Console account already. If you lost access, a Manager can reset it");
        }
        if (!online.isOnline(actor)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Run this command while you are in game");
        }
        String token = setupTokens.create(actor, settings.setupLinkLifetime());
        audit.record(actor, "console_setup_link", actor, null);
        return new ConsoleSetupResult(settings.address() + "/setup#" + token,
                Instant.now().plus(settings.setupLinkLifetime()).toEpochMilli());
    }

    @Transactional
    public SetupStart startSetup(String token) {
        SetupToken setup = setupToken(token);
        KnownPlayer player = players.find(setup.staff()).orElseThrow();
        Role role = staff.roleOf(setup.staff()).orElseThrow(() -> new RequestException(
                ErrorCodes.NO_PERMISSION, "You have no staff role in Argos any more"));
        String encrypted = setup.encryptedSecret();
        if (encrypted == null) {
            setupTokens.storeSecret(setup.tokenHash(), key.encrypt(Totp.base32(Totp.newSecret())));
            encrypted = setupToken(token).encryptedSecret();
        }
        byte[] secret = Totp.fromBase32(key.decrypt(encrypted));
        return new SetupStart(player.id(), player.name(), role.name(), Totp.base32(secret),
                Totp.uri(ISSUER, player.name(), secret), role.owner() && bootstrap.active(),
                setup.expiresAt());
    }

    /** Refuses a password the account could not have; {@link #completeSetup} checks it again. */
    public void checkSetupPassword(String token, String password) {
        SetupToken setup = setupToken(token);
        passwords.validate(password, players.find(setup.staff()).orElseThrow().name());
    }

    /**
     * Creates the account. It stays pending until a Manager approves it, unless a Manager enters the
     * bootstrap code from the Core's log.
     *
     * @return the backup codes, shown once
     */
    @Transactional
    public SetupDone completeSetup(String token, String password, String code, String bootstrapCode) {
        SetupToken setup = setupToken(token);
        KnownPlayer player = players.find(setup.staff()).orElseThrow();
        Role role = staff.roleOf(setup.staff()).orElseThrow(() -> new RequestException(
                ErrorCodes.NO_PERMISSION, "You have no staff role in Argos any more"));
        if (setup.encryptedSecret() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Open the setup link again");
        }
        passwords.validate(password, player.name());
        byte[] secret = Totp.fromBase32(key.decrypt(setup.encryptedSecret()));
        long step = Totp.matchingStep(secret, code == null ? null : code.strip(), Instant.now());
        if (step < 0) {
            throw new RequestException(ConsoleErrors.INVALID_CODE,
                    "This code is not right. Check that the time on your phone is set automatically");
        }
        if (!setupTokens.use(setup.tokenHash())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "This setup link was used already");
        }
        boolean bootstrapped = false;
        if (bootstrapCode != null && !bootstrapCode.isBlank()) {
            if (!role.owner() || !bootstrap.consume(bootstrapCode)) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "The bootstrap code is not right");
            }
            bootstrapped = true;
        }
        Status status = bootstrapped ? Status.ACTIVE : Status.PENDING;
        accounts.create(player.id(), passwords.hash(password), setup.encryptedSecret(), step, status,
                bootstrapped ? player.id() : null);
        List<String> codes = backupCodes.regenerate(player.id());
        JsonObject details = new JsonObject();
        details.addProperty("status", status.name());
        audit.record(player.id(), "console_account_created", player.id(), details);
        if (status == Status.PENDING) {
            alerts.send(Permission.STAFF_MANAGE, "alert.access-request", List.of(player.name()), null);
            inbox.toPermission(Permission.STAFF_MANAGE, player.id(), "access", null,
                    player.name() + " wants Console access", "/manage/staff");
        }
        return new SetupDone(status, codes);
    }

    private SetupToken setupToken(String token) {
        SetupToken setup = setupTokens.find(token).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "This setup link is invalid or expired. Run /console setup in game for a new one"));
        if (accounts.exists(setup.staff())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "You have a Console account already");
        }
        return setup;
    }

    // Login

    /** First step: the password. Wrong names and wrong passwords get the same answer. */
    public LoginStart login(String name, String password, String address) {
        Instant now = Instant.now();
        requireNotThrottled(name, address, now);
        Optional<Account> account = name == null || name.isBlank() ? Optional.empty() : accounts.findByName(name.strip());
        if (!passwords.matches(password, account.map(Account::passwordHash).orElse(null))) {
            throttle.failed(name, address, now);
            account.ifPresent(a -> audit.record(null, "console_login_failed", a.id(), null));
            throw wrongNameOrPassword();
        }
        Account found = account.get();
        if (barred(found)) {
            // Looks exactly like a wrong password, so nobody learns from the login that an account is locked.
            throttle.failed(name, address, now);
            JsonObject details = new JsonObject();
            details.addProperty("reason", found.status() == Status.LOCKED ? "locked" : "no role");
            audit.record(null, "console_login_failed", found.id(), details);
            throw wrongNameOrPassword();
        }
        requireUsable(found);
        requireConfirmed(found, now);
        Challenge challenge = challenges.create(found.id(), found.name());
        return new LoginStart(challenge.id, settings.inGameConfirmation() && online.isOnline(found.id()));
    }

    /** Second step: a TOTP or backup code. */
    @Transactional
    public LoginResult verifyCode(String challengeId, String code, String address, String userAgent) {
        Challenge challenge = challenge(challengeId);
        Instant now = Instant.now();
        requireNotThrottled(challenge.name, address, now);
        if (!challenge.countCodeAttempt()) {
            challenges.remove(challenge.id);
            throw new RequestException(ConsoleErrors.UNAUTHENTICATED, "Too many wrong codes. Enter your password again");
        }
        Account account = accountForLogin(challenge.staff);
        if (!secondFactor(account, code, now)) {
            throttle.failed(challenge.name, address, now);
            throw new RequestException(ConsoleErrors.INVALID_CODE, "This code is not right");
        }
        return finish(challenge, account, userAgent);
    }

    /**
     * Second step, the other way: the Console shows a four-digit number, and the player types it in game. At most
     * three prompts per staff member in 15 minutes, so nobody gets flooded into confirming by accident.
     */
    public int startInGameConfirmation(String challengeId) {
        Challenge challenge = challenge(challengeId);
        if (!settings.inGameConfirmation()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Confirming in game is switched off");
        }
        if (!online.isOnline(challenge.staff)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "You are not online in game");
        }
        if (!challenges.allowPrompt(challenge.staff, Instant.now())) {
            throw new RequestException(ConsoleErrors.THROTTLED, "You asked to confirm in game too often. Use your "
                    + "authenticator app, or try again in 15 minutes");
        }
        challenges.prepareConfirmation(challenge);
        connections.push(connection -> connection.server().role() == ServerRole.AGENT, Topics.CONSOLE_CONFIRM_PROMPT,
                new ConsoleConfirmPrompt(challenge.staff, challenge.id, List.of()));
        return challenge.number();
    }

    /** @return the login once the player clicked the right number, empty while they have not */
    @Transactional
    public Optional<LoginResult> pollInGameConfirmation(String challengeId, String userAgent) {
        Challenge challenge = challenge(challengeId);
        if (challenge.finished() && !challenge.confirmed()) {
            challenges.remove(challenge.id);
            throw new RequestException(ConsoleErrors.UNAUTHENTICATED, "The login was cancelled in game");
        }
        if (!challenge.confirmed()) {
            return Optional.empty();
        }
        return Optional.of(finish(challenge, accountForLogin(challenge.staff), userAgent));
    }

    /**
     * The number a player typed in game. A wrong one, or 0 for "not me", cancels the login and counts as a failed
     * attempt for the account.
     */
    public boolean confirmInGame(UUID player, String challengeId, int number) {
        boolean confirmed = challenges.confirm(challengeId, player, number);
        if (!confirmed) {
            players.find(player).ifPresent(known -> throttle.failedForAccount(known.name(), Instant.now()));
            audit.record(player, "console_confirm_rejected", player, null);
        }
        return confirmed;
    }

    private LoginResult finish(Challenge challenge, Account account, String userAgent) {
        if (!challenge.finish()) {
            throw new RequestException(ConsoleErrors.UNAUTHENTICATED, "Your login expired. Enter your password again");
        }
        challenges.remove(challenge.id);
        return startSession(account, userAgent, null);
    }

    /** @param method what was used instead of password and code, or {@code null} */
    LoginResult startSession(Account account, String userAgent, String method) {
        String token = sessions.create(account.id(), userAgent);
        accounts.recordLogin(account.id());
        throttle.succeeded(account.name());
        JsonObject details = null;
        if (method != null) {
            details = new JsonObject();
            details.addProperty("with", method);
        }
        audit.record(account.id(), "console_login", account.id(), details);
        Session session = sessions.find(token).orElseThrow();
        return new LoginResult(token, new ConsoleUser(account.id(), account.name(), account.role(), session));
    }

    // Passkeys

    /** For the login with a passkey: the device offers the passkeys it has for this site. */
    public Map<String, Object> passkeyLoginOptions(String address) {
        requireAddressNotThrottled(address, Instant.now());
        return passkeys.assertionOptions(null);
    }

    /**
     * Logs in with a passkey: it replaces password and code, since the device checked the user's fingerprint, face
     * or PIN. Locked accounts, missing roles and unconfirmed roles stop it as they stop the password.
     */
    @Transactional
    public LoginResult loginWithPasskey(String challengeId, Passkeys.Assertion assertion, String address,
            String userAgent) {
        Instant now = Instant.now();
        requireAddressNotThrottled(address, now);
        UUID staffId;
        try {
            staffId = passkeys.verifyLogin(challengeId, assertion);
        } catch (RequestException e) {
            throttle.failedForAddress(address, now);
            throw e;
        }
        return startSession(accountForLogin(staffId), userAgent, "passkey");
    }

    /** For confirming with a passkey: only the account's own passkeys. */
    public Map<String, Object> passkeyConfirmOptions(ConsoleUser user) {
        if (!passkeys.any(user.id())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "You have no passkey yet");
        }
        return passkeys.assertionOptions(user.id());
    }

    /** A passkey instead of a code unlocks sensitive actions for a few minutes. */
    @Transactional
    public void stepUpWithPasskey(ConsoleUser user, String challengeId, Passkeys.Assertion assertion, String address) {
        Instant now = Instant.now();
        requireNotThrottled(user.name(), address, now);
        usableAccount(user.id());
        try {
            passkeys.verifyFor(user.id(), challengeId, assertion);
        } catch (RequestException e) {
            throttle.failed(user.name(), address, now);
            throw e;
        }
        sessions.stepUp(user.session().tokenHash());
        JsonObject details = new JsonObject();
        details.addProperty("with", "passkey");
        audit.record(user.id(), "console_step_up", user.id(), details);
    }

    public Map<String, Object> passkeyRegistrationOptions(ConsoleUser user) {
        return passkeys.registrationOptions(user.id(), user.name());
    }

    @Transactional
    public void addPasskey(ConsoleUser user, String challengeId, String name, Passkeys.Attestation attestation) {
        usableAccount(user.id());
        long id = passkeys.register(user.id(), challengeId, name, attestation);
        JsonObject details = new JsonObject();
        details.addProperty("passkey", id);
        audit.record(user.id(), "console_passkey_added", user.id(), details);
    }

    public List<Passkeys.Stored> passkeys(ConsoleUser user) {
        return passkeys.list(user.id());
    }

    @Transactional
    public void removePasskey(ConsoleUser user, long id) {
        String name = passkeys.delete(user.id(), id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "There is no such passkey"));
        JsonObject details = new JsonObject();
        details.addProperty("name", name);
        audit.record(user.id(), "console_passkey_removed", user.id(), details);
    }

    private Challenge challenge(String id) {
        return challenges.find(id).orElseThrow(() -> new RequestException(ConsoleErrors.UNAUTHENTICATED,
                "Your login expired. Enter your password again"));
    }

    // Sessions

    /** The user behind a session cookie, if the session, the account and the staff role are all still valid. */
    public Optional<ConsoleUser> authenticate(String token) {
        Optional<Session> session = sessions.find(token);
        if (session.isEmpty()) {
            return Optional.empty();
        }
        Optional<Account> account = accounts.find(session.get().staff())
                .filter(a -> a.status() == Status.ACTIVE && a.role() != null);
        if (account.isEmpty() || !roleSync.confirmed(account.get().id(), account.get().role(), Instant.now())) {
            return Optional.empty();
        }
        sessions.touch(session.get());
        return Optional.of(new ConsoleUser(account.get().id(), account.get().name(), account.get().role(),
                session.get()));
    }

    public boolean steppedUp(ConsoleUser user) {
        Instant stepUpAt = user.session().stepUpAt();
        return stepUpAt != null && stepUpAt.plus(settings.stepUpWindow()).isAfter(Instant.now());
    }

    public Duration stepUpWindow() {
        return settings.stepUpWindow();
    }

    /** A fresh code unlocks sensitive actions for a few minutes. */
    @Transactional
    public void stepUp(ConsoleUser user, String code, String address) {
        Instant now = Instant.now();
        requireNotThrottled(user.name(), address, now);
        Account account = usableAccount(user.id());
        if (!secondFactor(account, code, now)) {
            throttle.failed(user.name(), address, now);
            throw new RequestException(ConsoleErrors.INVALID_CODE, "This code is not right");
        }
        sessions.stepUp(user.session().tokenHash());
        audit.record(user.id(), "console_step_up", user.id(), null);
    }

    /**
     * Checks the code sent with an action that needs one every time, like locking an account or changing a role.
     * Called inside the action's transaction, so a refused action does not use up the code.
     */
    @Transactional
    public void confirm(ConsoleUser user, String code, String address) {
        if (code == null || code.isBlank()) {
            throw new RequestException(ConsoleErrors.CODE_REQUIRED, "Confirm this with a code from your authenticator app");
        }
        Instant now = Instant.now();
        requireNotThrottled(user.name(), address, now);
        Account account = usableAccount(user.id());
        if (code.startsWith(PASSKEY_PREFIX)) {
            confirmWithPasskey(user, code.substring(PASSKEY_PREFIX.length()), address, now);
            sessions.stepUp(user.session().tokenHash());
            return;
        }
        if (!secondFactor(account, code, now)) {
            throttle.failed(user.name(), address, now);
            throw new RequestException(ConsoleErrors.INVALID_CODE,
                    "This code is not right or was used already. Wait for the next one");
        }
        // A code just entered counts as a fresh one for the other sensitive actions too.
        sessions.stepUp(user.session().tokenHash());
    }

    /**
     * A passkey sent as the code of an action: {@code passkey:} and the Base64URL of
     * {@code {"challengeId": ..., "credential": {...}}}.
     */
    private void confirmWithPasskey(ConsoleUser user, String encoded, String address, Instant now) {
        try {
            JsonObject json = JsonParser.parseString(new String(Base64.getUrlDecoder().decode(encoded),
                    StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject credential = json.getAsJsonObject("credential");
            passkeys.verifyFor(user.id(), json.get("challengeId").getAsString(), new Passkeys.Assertion(
                    string(credential, "id"), string(credential, "authenticatorData"),
                    string(credential, "clientDataJSON"), string(credential, "signature"),
                    string(credential, "userHandle")));
        } catch (RequestException e) {
            throttle.failed(user.name(), address, now);
            throw new RequestException(ConsoleErrors.INVALID_CODE, e.getMessage());
        } catch (RuntimeException e) {
            throttle.failed(user.name(), address, now);
            throw new RequestException(ConsoleErrors.INVALID_CODE, "This passkey could not be confirmed");
        }
    }

    private static String string(JsonObject object, String name) {
        return object.has(name) && !object.get(name).isJsonNull() ? object.get(name).getAsString() : null;
    }

    public void logout(ConsoleUser user) {
        sessions.delete(user.session().tokenHash());
        audit.record(user.id(), "console_logout", user.id(), null);
    }

    /** Ends all other sessions of the user. */
    public int logoutOthers(ConsoleUser user) {
        int ended = sessions.deleteAll(user.id(), user.session().tokenHash());
        audit.record(user.id(), "console_logout_others", user.id(), null);
        return ended;
    }

    public boolean endSession(ConsoleUser user, String sessionId) {
        boolean ended = sessions.delete(user.id(), sessionId);
        if (ended) {
            audit.record(user.id(), "console_session_ended", user.id(), null);
        }
        return ended;
    }

    public List<Session> sessions(ConsoleUser user) {
        return sessions.of(user.id());
    }

    public Duration sessionLifetime() {
        return sessions.lifetime();
    }

    @Transactional
    public void changePassword(ConsoleUser user, String current, String next) {
        Account account = usableAccount(user.id());
        Instant now = Instant.now();
        Duration wait = throttle.waitForAccount(account.name(), now);
        if (!wait.isZero()) {
            throw new RequestException(ConsoleErrors.THROTTLED, "Too many wrong passwords. Try again in "
                    + Math.max(1, wait.toMinutes()) + " minutes");
        }
        if (!passwords.matches(current, account.passwordHash())) {
            // Counts like a wrong login, so a session cannot be used to guess the password.
            throttle.failedForAccount(account.name(), now);
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Your current password is not right");
        }
        passwords.validate(next, account.name());
        accounts.setPassword(user.id(), passwords.hash(next));
        sessions.deleteAll(user.id(), user.session().tokenHash());
        audit.record(user.id(), "console_password_changed", user.id(), null);
    }

    @Transactional
    public List<String> newBackupCodes(ConsoleUser user) {
        List<String> codes = backupCodes.regenerate(user.id());
        audit.record(user.id(), "console_backup_codes", user.id(), null);
        return codes;
    }

    public int remainingBackupCodes(UUID staffId) {
        return backupCodes.remaining(staffId);
    }

    // Administration by Managers

    @Transactional
    public void approve(UUID actor, UUID target) {
        staff.require(actor, Permission.STAFF_MANAGE);
        Account account = accounts.find(target).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "This staff member has no Console account"));
        if (account.role() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give " + account.name() + " a staff role first");
        }
        accounts.approve(target, actor);
        audit.record(actor, "console_account_approved", target, null);
    }

    /** Only Managers manage accounts, and never their own. */
    private void requireMayLock(UUID actor, UUID target) {
        staff.require(actor, Permission.STAFF_MANAGE);
        if (actor.equals(target)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "You cannot lock or unlock your own account");
        }
    }

    @Transactional
    public void lock(UUID actor, UUID target, String reason) {
        requireMayLock(actor, target);
        if (reason == null || reason.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give a reason");
        }
        if (!accounts.exists(target)) {
            throw new RequestException(ErrorCodes.NOT_FOUND, "This staff member has no Console account");
        }
        accounts.lock(target, reason.strip());
        sessions.deleteAll(target, null);
        JsonObject details = new JsonObject();
        details.addProperty("reason", reason.strip());
        audit.record(actor, "console_account_locked", target, details);
    }

    /** Lets a locked account in again. Accounts waiting for approval go through {@link #approve} instead. */
    @Transactional
    public void unlock(UUID actor, UUID target) {
        requireMayLock(actor, target);
        Account account = accounts.find(target).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "This staff member has no Console account"));
        if (account.status() != Status.LOCKED) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, account.name() + "'s account is not locked");
        }
        if (account.role() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give " + account.name() + " a staff role first");
        }
        accounts.approve(target, actor);
        audit.record(actor, "console_account_unlocked", target, null);
    }

    /** Deletes the account, e.g. after its owner lost their phone; they can set up a new one in game. */
    @Transactional
    public void reset(UUID actor, UUID target) {
        staff.require(actor, Permission.STAFF_MANAGE);
        if (actor.equals(target)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Ask another Manager to reset your account");
        }
        sessions.deleteAll(target, null);
        accounts.delete(target);
        audit.record(actor, "console_account_reset", target, null);
    }

    /**
     * Unlocks an account from the command line, for when no Manager can log in any more, e.g. after all Managers
     * were locked out. Whoever runs the Core's command line already controls the Core.
     *
     * @return false if there is no locked account
     */
    @Transactional
    public boolean unlockFromCommandLine(UUID target) {
        Optional<Account> account = accounts.find(target).filter(found -> found.status() == Status.LOCKED);
        if (account.isEmpty()) {
            return false;
        }
        accounts.approve(target, null);
        JsonObject details = new JsonObject();
        details.addProperty("source", "command line");
        audit.record(null, "console_account_unlocked", target, details);
        return true;
    }

    /** Deletes an account from the command line; its owner can set up a new one in game. */
    @Transactional
    public boolean resetFromCommandLine(UUID target) {
        if (accounts.find(target).isEmpty()) {
            return false;
        }
        sessions.deleteAll(target, null);
        accounts.delete(target);
        JsonObject details = new JsonObject();
        details.addProperty("source", "command line");
        audit.record(null, "console_account_reset", target, details);
        return true;
    }

    /**
     * The proxy, or a standalone server, reported that the player lacks {@code argos.console.access}; a staff member's
     * account is locked. Never Manager's: that role never comes from a permission node, so a node cannot take it away,
     * and someone always remains who can unlock the others.
     */
    @Transactional
    public void permissionMissing(UUID player, String server) {
        Optional<Role> role = staff.roleOf(player);
        if (role.isEmpty() || role.get().owner()) {
            return;
        }
        if (accounts.lock(player, "No permission argos.console.access on " + server)) {
            sessions.deleteAll(player, null);
            JsonObject details = new JsonObject();
            details.addProperty("server", server);
            audit.record(null, "console_account_locked", player, details);
            String name = players.find(player).map(KnownPlayer::name).orElse("?");
            alerts.send(Permission.STAFF_MANAGE, "alert.console-locked", List.of(name, server), null);
        }
    }

    // Shared checks

    private boolean secondFactor(Account account, String code, Instant now) {
        String value = code == null ? "" : code.replace(" ", "");
        if (value.length() == Totp.DIGITS && value.chars().allMatch(Character::isDigit)) {
            long step = Totp.matchingStep(Totp.fromBase32(key.decrypt(account.totpSecret())), value, now);
            return step >= 0 && accounts.useTotpStep(account.id(), step);
        }
        if (BackupCodes.looksLikeBackupCode(value) && backupCodes.use(account.id(), value)) {
            audit.record(account.id(), "console_backup_code_used", account.id(), null);
            return true;
        }
        return false;
    }

    /** Locked accounts and those without a staff role cannot log in. */
    private static boolean barred(Account account) {
        return account.status() == Status.LOCKED || account.role() == null;
    }

    private static RequestException wrongNameOrPassword() {
        return new RequestException(ConsoleErrors.UNAUTHENTICATED, "Wrong name or password");
    }

    /** During a login, an account locked meanwhile ends it like a wrong password, without saying why. */
    private Account accountForLogin(UUID id) {
        Account account = accounts.find(id).filter(found -> !barred(found)).orElseThrow(ConsoleAuth::wrongNameOrPassword);
        requireUsable(account);
        requireConfirmed(account, Instant.now());
        return account;
    }

    /** With roles from permission nodes, the role has to have been confirmed in game; see {@link RoleSync}. */
    private void requireConfirmed(Account account, Instant now) {
        if (!roleSync.confirmed(account.id(), account.role(), now)) {
            throw new RequestException(ConsoleErrors.CONFIRM_IN_GAME, "Join the Minecraft server once, so Argos "
                    + "can confirm your staff role, then log in again");
        }
    }

    private Account usableAccount(UUID id) {
        Account account = accounts.find(id).orElseThrow(() -> new RequestException(ConsoleErrors.UNAUTHENTICATED,
                "This account does not exist any more"));
        requireUsable(account);
        return account;
    }

    private static void requireUsable(Account account) {
        if (account.status() == Status.PENDING) {
            throw new RequestException(ConsoleErrors.ACCOUNT_PENDING,
                    "Your account is waiting for a Manager to approve it");
        }
        if (account.status() == Status.LOCKED) {
            throw new RequestException(ConsoleErrors.ACCOUNT_LOCKED, "Your account is locked"
                    + (account.statusReason() == null ? "" : ": " + account.statusReason()));
        }
        if (account.role() == null) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "You have no staff role in Argos any more");
        }
    }

    void requireAddressNotThrottled(String address, Instant now) {
        Duration wait = throttle.waitForAddress(address, now);
        if (!wait.isZero()) {
            long minutes = Math.max(1, (wait.toSeconds() + 59) / 60);
            throw new RequestException(ConsoleErrors.THROTTLED, "Too many failed attempts. Try again in " + minutes
                    + (minutes == 1 ? " minute" : " minutes"));
        }
    }

    private void requireNotThrottled(String name, String address, Instant now) {
        Duration wait = throttle.wait(name, address, now);
        if (!wait.isZero()) {
            long minutes = Math.max(1, (wait.toSeconds() + 59) / 60);
            throw new RequestException(ConsoleErrors.THROTTLED, "Too many failed attempts. Try again in " + minutes
                    + (minutes == 1 ? " minute" : " minutes"));
        }
    }
}
