package dev.argos.core.servers;

import dev.argos.protocol.Hello;
import dev.argos.protocol.ServerRole;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ServerRegistry {

    private final JdbcClient jdbc;

    public ServerRegistry(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<RegisteredServer> authenticate(String token) {
        return jdbc.sql("SELECT id, name, role FROM servers WHERE token_hash = ? AND revoked_at IS NULL")
                .param(Tokens.hash(token))
                .query((rs, row) -> new RegisteredServer(rs.getLong("id"), rs.getString("name"),
                        ServerRole.valueOf(rs.getString("role"))))
                .optional();
    }

    /** Registers a new server and returns its token. The token cannot be looked up again afterwards. */
    public String register(String name, ServerRole role) {
        String token = Tokens.generate();
        jdbc.sql("INSERT INTO servers (name, role, token_hash) VALUES (?, ?, ?)")
                .params(name, role.name(), Tokens.hash(token))
                .update();
        return token;
    }

    /** Creates or updates a server with a token chosen by the caller, for development setups. */
    public void registerWithToken(String name, ServerRole role, String token) {
        jdbc.sql("""
                INSERT INTO servers (name, role, token_hash) VALUES (?, ?, ?)
                ON CONFLICT (name) DO UPDATE
                    SET role = EXCLUDED.role, token_hash = EXCLUDED.token_hash, revoked_at = NULL
                """)
                .params(name, role.name(), Tokens.hash(token))
                .update();
    }

    public void recordHello(long id, Hello hello) {
        jdbc.sql("""
                UPDATE servers
                SET last_seen = now(), platform = ?, platform_version = ?, plugin_version = ?, protocol_version = ?
                WHERE id = ?
                """)
                .params(hello.platform(), hello.platformVersion(), hello.pluginVersion(), hello.protocolVersion(), id)
                .update();
    }
}
