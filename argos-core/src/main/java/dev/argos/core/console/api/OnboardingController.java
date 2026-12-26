package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.api.ServerRegistration.Token;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.console.auth.Onboarding;
import dev.argos.core.console.auth.Onboarding.Finished;
import dev.argos.core.console.auth.Onboarding.NewManager;
import dev.argos.core.console.auth.Onboarding.Step;
import dev.argos.core.console.auth.Onboarding.Visit;
import dev.argos.core.console.web.OnboardingCookie;
import dev.argos.core.console.web.SessionCookie;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.RoleSettings;
import dev.argos.core.staff.RoleSync;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Setting up Argos in the browser, see {@link Onboarding}. Until the first Manager has an account, nobody is logged
 * in: those endpoints are open in {@code ConsoleRequestFilter} and ask for the visit themselves. What comes after the
 * account needs the login of a Manager like everything else.
 */
@RestController
@RequestMapping("/api/onboarding")
class OnboardingController {

    private static final int PLAYERS = 50;
    private static final int PEOPLE_AT_ONCE = 100;

    private final Onboarding onboarding;
    private final OnboardingCookie cookie;
    private final SessionCookie sessionCookie;
    private final ServerRegistration servers;
    private final PlayerQueries players;
    private final ConsoleAuth auth;
    private final Access access;
    private final RoleSync roleSync;
    private final StaffRoles staffRoles;

    OnboardingController(Onboarding onboarding, OnboardingCookie cookie, SessionCookie sessionCookie,
            ServerRegistration servers, PlayerQueries players, ConsoleAuth auth, Access access, RoleSync roleSync,
            StaffRoles staffRoles) {
        this.onboarding = onboarding;
        this.cookie = cookie;
        this.sessionCookie = sessionCookie;
        this.servers = servers;
        this.players = players;
        this.auth = auth;
        this.access = access;
        this.roleSync = roleSync;
        this.staffRoles = staffRoles;
    }

    /**
     * @param open whether the bootstrap code opens the onboarding
     * @param first whether nobody has a Console account yet, so there is nothing else to do on the login page
     * @param visit {@code null} before the code was entered
     */
    record State(boolean open, boolean first, VisitView visit) {
    }

    /** @param player whom the visitor chose, {@code null} before */
    record VisitView(Instant expiresAt, NewManager player) {
    }

    record EnterRequest(String code) {
    }

    /** @param address where the plugins find the Core */
    record Servers(String address, List<Views.Server> servers) {
    }

    record ServerRequest(String name, ServerRole role) {
    }

    record ChooseRequest(UUID id) {
    }

    record PasswordRequest(String password) {
    }

    record CompleteRequest(String password, String code) {
    }

    record Complete(List<String> backupCodes, Views.Me me) {
    }

    /** Public, so the login page can point here. Says no more than that nobody has access yet. */
    @GetMapping
    State state(HttpServletRequest http) {
        return state(visit(http));
    }

    private State state(Optional<Visit> visit) {
        return new State(onboarding.open(), onboarding.first(), visit.map(found ->
                new VisitView(found.expiresAt(), onboarding.chosen(found).orElse(null))).orElse(null));
    }

    @PostMapping("/enter")
    State enter(@RequestBody EnterRequest request, HttpServletRequest http, HttpServletResponse response) {
        String token = onboarding.enter(request.code(), http.getRemoteAddr());
        cookie.set(response, token, onboarding.visitLifetime());
        return state(onboarding.find(token));
    }

    @GetMapping("/servers")
    Servers servers(HttpServletRequest http) {
        requireVisit(http);
        return new Servers(onboarding.pluginAddress(),
                servers.list().stream().filter(server -> server.revokedAt() == null).toList());
    }

    @PostMapping("/servers")
    Token addServer(@RequestBody ServerRequest request, HttpServletRequest http) {
        requireVisit(http);
        return servers.add(null, request.name(), request.role());
    }

    @PostMapping("/servers/token")
    Token renewToken(@RequestBody ServerRequest request, HttpServletRequest http) {
        requireVisit(http);
        return servers.renewToken(null, servers.requireUnused(request.name()).name());
    }

    @PostMapping("/servers/remove")
    void removeServer(@RequestBody ServerRequest request, HttpServletRequest http) {
        requireVisit(http);
        servers.remove(null, request.name());
    }

    @GetMapping("/players")
    List<Views.Candidate> players(@RequestParam(required = false) String q, HttpServletRequest http) {
        requireVisit(http);
        return players.candidates(q, PLAYERS);
    }

    @PostMapping("/choose")
    NewManager choose(@RequestBody ChooseRequest request, HttpServletRequest http) {
        return onboarding.choose(requireVisit(http), request.id());
    }

    @PostMapping("/password")
    void password(@RequestBody PasswordRequest request, HttpServletRequest http) {
        onboarding.checkPassword(requireVisit(http), request.password());
    }

    /** Logs the new Manager in right away: they just proved both the password and the app. */
    @PostMapping("/complete")
    Complete complete(@RequestBody CompleteRequest request, HttpServletRequest http, HttpServletResponse response) {
        Finished finished = onboarding.finish(requireVisit(http), request.password(), request.code(),
                http.getHeader(HttpHeaders.USER_AGENT));
        cookie.clear(response);
        sessionCookie.set(response, finished.login().sessionToken(), auth.sessionLifetime());
        return new Complete(finished.backupCodes(), AuthController.me(finished.login().user(), auth));
    }

    private Optional<Visit> visit(HttpServletRequest http) {
        return cookie.read(http).flatMap(onboarding::find);
    }

    private Visit requireVisit(HttpServletRequest http) {
        return onboarding.require(cookie.read(http).orElse(null));
    }

    // Logged in as Manager

    record Progress(Step next) {
    }

    record Person(UUID id, Long roleId) {
    }

    /** @param people who gets which role; only where the Console gives out the roles */
    record TeamRequest(RoleSettings.Source source, List<Person> people) {
    }

    @GetMapping("/progress")
    Progress progress(ConsoleUser user) {
        requireManager(user);
        return new Progress(onboarding.next());
    }

    @PutMapping("/progress")
    Progress progress(ConsoleUser user, @RequestBody Progress request) {
        requireManager(user);
        if (request.next() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose a step");
        }
        onboarding.next(user.id(), request.next());
        return new Progress(onboarding.next());
    }

    /** Where roles come from and the first staff in one go, so it takes one code and not one for each person. */
    @PostMapping("/team")
    @Transactional
    void team(ConsoleUser user, @RequestBody TeamRequest request, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        List<Person> people = request.people() == null ? List.of() : request.people();
        if (request.source() == null || people.size() > PEOPLE_AT_ONCE) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, request.source() == null
                    ? "Choose the source of roles" : "Add at most " + PEOPLE_AT_ONCE + " people at once");
        }
        roleSync.switchSource(user.id(), request.source());
        people.forEach(person -> staffRoles.set(user, person.id(), person.roleId()));
    }

    private static void requireManager(ConsoleUser user) {
        if (!user.role().owner()) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Only a Manager sets up Argos");
        }
    }
}
