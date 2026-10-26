package dev.argos.core;

import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.ServerRole;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Profile;

/**
 * What the load test needs in the Core: one proxy and {@code argos.loadtest.agents} game servers, and a Supporter
 * with a Console account through which the simulator measures how fast the Console answers. Tokens, password and
 * code secret are fixed and known, so the simulator can use them; they exist only in this test profile, with an
 * embedded database that is gone after every run, and must never be used anywhere else.
 */
@TestConfiguration(proxyBeanMethods = false)
@Profile("loadtest")
class LoadTestServers implements SmartInitializingSingleton {

    static final String PROXY = "load-proxy";
    static final String AGENT_PREFIX = "load-agent-";
    static final String TOKEN_PREFIX = "loadtest-token-";
    static final String OBSERVER = "LoadObserver";

    private static final Logger log = LoggerFactory.getLogger(LoadTestServers.class);

    private final ServerRegistry registry;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final RoleRepository roles;
    private final TestAccounts accounts;
    private final int agents;
    private final String password;
    private final String totpSecret;

    LoadTestServers(ServerRegistry registry, org.springframework.jdbc.core.simple.JdbcClient jdbc,
            PlayerDirectory players, StaffDirectory staff, RoleRepository roles,
            TestAccounts accounts, @Value("${argos.loadtest.agents:100}") int agents,
            @Value("${argos.loadtest.observer.password}") String password,
            @Value("${argos.loadtest.observer.totp-secret}") String totpSecret) {
        this.registry = registry;
        this.jdbc = jdbc;
        this.players = players;
        this.staff = staff;
        this.roles = roles;
        this.accounts = accounts;
        this.agents = agents;
        this.password = password;
        this.totpSecret = totpSecret;
    }

    @Override
    public void afterSingletonsInstantiated() {
        // The observer gets its role directly, as in the Console.
        jdbc.sql("INSERT INTO core_settings (key, value) VALUES ('role_source', '{\"mode\": \"CONSOLE\"}'::jsonb) "
                + "ON CONFLICT (key) DO NOTHING").update();
        registry.registerWithToken(PROXY, ServerRole.GATEWAY, TOKEN_PREFIX + PROXY);
        for (int i = 1; i <= agents; i++) {
            registry.registerWithToken(AGENT_PREFIX + i, ServerRole.AGENT, TOKEN_PREFIX + AGENT_PREFIX + i);
        }
        UUID observer = UUID.nameUUIDFromBytes(("OfflinePlayer:" + OBSERVER).getBytes(StandardCharsets.UTF_8));
        players.touch(observer, OBSERVER, Instant.now());
        staff.assign(observer, roles.findByName("Supporter").orElseThrow());
        accounts.createActive(observer, password, totpSecret);
        log.warn("Load test: registered {} and {} game servers with fixed tokens, and the Console account {}. "
                + "Never use this profile in production.", PROXY, agents, OBSERVER);
    }
}
