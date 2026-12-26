package dev.argos.gateway;

import dev.argos.common.CoreConnectionConfig;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * The Gateway's {@code config.properties}, the same on Velocity and BungeeCord.
 *
 * @param allowWhenCoreUnknown let players in while no punishments from the Core are known at all, e.g. on the very
 *     first start with the Core unreachable
 * @param inGamePunishments allow {@code /punish} in game at any time, not only in emergency mode. Only the proxy
 *     can switch this on, never a game server behind it.
 * @param appeal another place where banned players can appeal, shown on the ban screen; blank for the Core's page
 * @param consoleAccessCheck tell the Core whether staff have {@code argos.console.access}, at login and at every server
 *     switch; without it, the Core locks their Console account. Only the proxy reports this, never a game server.
 */
public record GatewayConfig(CoreConnectionConfig connection, boolean allowWhenCoreUnknown, boolean inGamePunishments,
        String appeal, boolean consoleAccessCheck) {

    public static final String FILE_NAME = "config.properties";

    private static final String DEFAULTS = """
            # Connection to the Argos Core.
            # WebSocket address of the Core, e.g. wss://argos.example.com/agent
            core.url=ws://localhost:8080/agent
            # Token of this proxy. Create one with the Core's --add-server option (later in the Console).
            core.token=
            # Unencrypted ws:// only works to this machine (localhost). Set this to true to allow it to another
            # machine, e.g. over a private network you trust; the token and players' addresses then cross it
            # unencrypted.
            core.allow-insecure=false

            # Let players in while no punishments are known yet, e.g. on the very first start with the Core
            # unreachable. Once the proxy has talked to the Core, it keeps a copy and checks against that.
            login.allow-when-core-unknown=true

            # Punishments are issued in the Console, as the verdict of a case. In game, staff only have immediate
            # measures (/securityban, /kick, /mute up to an hour), and /punish works while the emergency mode
            # is on. Set this to true to allow /punish in game at any time, e.g. on a network without anyone
            # using the Console.
            punishments.in-game=false

            # Another place where banned players can appeal, e.g. a Discord invite or a website, shown at the bottom of
            # the ban screen. Leave it empty to use the Core's appeal page, if the Core has appeals switched on.
            appeal=

            # Staff need the permission argos.console.access, checked here at login and at every server switch
            # (with that server as LuckPerms context), or the Core locks their Console account. Permission plugins
            # can take Console access away this way, never give it. Manager is never locked by it. Set this to
            # false if this proxy's permission plugin does not hand out argos.console.access.
            console.access-check=true
            """;

    /**
     * Loads the settings, writing a default file first if there is none.
     *
     * @throws IllegalArgumentException if a value is missing or invalid
     */
    public static GatewayConfig load(Path dataDirectory) throws IOException {
        Path file = dataDirectory.resolve(FILE_NAME);
        if (Files.notExists(file)) {
            Files.createDirectories(dataDirectory);
            Files.writeString(file, DEFAULTS);
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        return new GatewayConfig(
                CoreConnectionConfig.of(properties.getProperty("core.url"), properties.getProperty("core.token"),
                        Boolean.parseBoolean(properties.getProperty("core.allow-insecure", "false").trim())),
                Boolean.parseBoolean(properties.getProperty("login.allow-when-core-unknown", "true").trim()),
                Boolean.parseBoolean(properties.getProperty("punishments.in-game", "false").trim()),
                properties.getProperty("appeal", "").trim(),
                Boolean.parseBoolean(properties.getProperty("console.access-check", "true").trim()));
    }
}
