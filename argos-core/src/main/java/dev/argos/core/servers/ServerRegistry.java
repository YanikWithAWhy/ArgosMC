package dev.argos.core.servers;

import dev.argos.core.support.Sql;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ServerRole;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ServerRegistry {

    private final JdbcClient jdbc;

    public ServerRegistry(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A server as the Console lists it. */
    public record ServerDetails(long id, String name, ServerRole role, String platform, String platformVersion,
            String pluginVersion, Integer protocolVersion, boolean inGamePunishments, Instant createdAt,
            Instant lastSeen, Instant revokedAt) {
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

    /** A new token for a server; the old one stops working at once. Also brings a removed server back. */
    public Optional<String> rotateToken(String name) {
        String token = Tokens.generate();
        // A new token may be used by a differently set up server, so standalone is decided anew.
        int updated = jdbc.sql("UPDATE servers SET token_hash = ?, revoked_at = NULL, standalone = NULL WHERE name = ?")
                .params(Tokens.hash(token), name)
                .update();
        return updated == 0 ? Optional.empty() : Optional.of(token);
    }

    /** The server's token stops working. Its data stays, since events and sessions refer to it. */
    public boolean revoke(String name) {
        return jdbc.sql("UPDATE servers SET revoked_at = now() WHERE name = ? AND revoked_at IS NULL")
                .param(name)
                .update() > 0;
    }

    /** Deletes a server that never connected, so nothing refers to it. @return whether there was one */
    public boolean removeUnused(String name) {
        return jdbc.sql("DELETE FROM servers WHERE name = ? AND last_seen IS NULL").param(name).update() > 0;
    }

    public boolean exists(String name) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM servers WHERE name = ?)").param(name).query(Boolean.class).single();
    }

    /**
     * Whether the server runs standalone, as its first connection said; empty before the first connection. Pinned,
     * so a game server behind a proxy cannot later claim the rights of a login server.
     */
    public Optional<Boolean> standalone(long id) {
        return jdbc.sql("SELECT standalone FROM servers WHERE id = ? AND standalone IS NOT NULL").param(id)
                .query(Boolean.class).optional();
    }

    public void pinStandalone(long id, boolean standalone) {
        jdbc.sql("UPDATE servers SET standalone = ? WHERE id = ? AND standalone IS NULL").params(standalone, id).update();
    }

    public void recordHello(long id, Hello hello) {
        jdbc.sql("""
                UPDATE servers
                SET last_seen = now(), platform = ?, platform_version = ?, plugin_version = ?, protocol_version = ?,
                    ingame_punishments = ?
                WHERE id = ?
                """)
                .params(hello.platform(), hello.platformVersion(), hello.pluginVersion(), hello.protocolVersion(),
                        hello.handlesLogins() && hello.inGamePunishments(), id)
                .update();
    }

    /** Whether the config of a proxy or standalone server allows {@code /punish} in game at any time. */
    public boolean loginServerAllowsInGamePunishments() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM servers WHERE ingame_punishments AND revoked_at IS NULL)")
                .query(Boolean.class)
                .single();
    }

    public List<ServerDetails> all() {
        return jdbc.sql("""
                SELECT id, name, role, platform, platform_version, plugin_version, protocol_version, ingame_punishments,
                       created_at, last_seen, revoked_at
                FROM servers ORDER BY revoked_at IS NOT NULL, role DESC, name
                """)
                .query((rs, row) -> new ServerDetails(rs.getLong("id"), rs.getString("name"),
                        ServerRole.valueOf(rs.getString("role")), rs.getString("platform"),
                        rs.getString("platform_version"), rs.getString("plugin_version"),
                        Sql.integer(rs, "protocol_version"), rs.getBoolean("ingame_punishments"),
                        Sql.instant(rs, "created_at"), Sql.instant(rs, "last_seen"), Sql.instant(rs, "revoked_at")))
                .list();
    }
}
