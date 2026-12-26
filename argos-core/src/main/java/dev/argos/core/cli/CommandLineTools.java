package dev.argos.core.cli;

import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.ServerRole;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Admin tasks from the command line, until the Console can do them. Each one runs and exits:
 * <pre>
 * java -jar argos-core.jar --add-server=lobby --role=agent
 * java -jar argos-core.jar --set-role=Steve --role=manager
 * java -jar argos-core.jar --remove-role=Steve
 * java -jar argos-core.jar --unlock-console=Steve
 * java -jar argos-core.jar --reset-console=Steve
 * </pre>
 */
@Component
public class CommandLineTools implements ApplicationRunner {

    private static final String ADD_SERVER = "add-server";
    private static final String SET_ROLE = "set-role";
    private static final String REMOVE_ROLE = "remove-role";
    private static final String UNLOCK_CONSOLE = "unlock-console";
    private static final String RESET_CONSOLE = "reset-console";
    private static final List<String> TOOLS = List.of(ADD_SERVER, SET_ROLE, REMOVE_ROLE, UNLOCK_CONSOLE, RESET_CONSOLE);

    private final ServerRegistry servers;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final RoleRepository roles;
    private final ConfigurableApplicationContext context;
    private final ConsoleAuth console;

    CommandLineTools(ServerRegistry servers, PlayerDirectory players, StaffDirectory staff, RoleRepository roles,
            ConfigurableApplicationContext context, ConsoleAuth console) {
        this.console = console;
        this.servers = servers;
        this.players = players;
        this.staff = staff;
        this.roles = roles;
        this.context = context;
    }

    public static boolean isRequested(String[] args) {
        return Arrays.stream(args).anyMatch(arg -> TOOLS.stream().anyMatch(tool -> arg.startsWith("--" + tool)));
    }

    @Override
    public void run(ApplicationArguments args) {
        if (args.containsOption(ADD_SERVER)) {
            addServer(value(args, ADD_SERVER), args);
        } else if (args.containsOption(SET_ROLE)) {
            setRole(value(args, SET_ROLE), args);
        } else if (args.containsOption(REMOVE_ROLE)) {
            removeRole(value(args, REMOVE_ROLE));
        } else if (args.containsOption(UNLOCK_CONSOLE)) {
            KnownPlayer player = player(value(args, UNLOCK_CONSOLE));
            System.out.println(console.unlockFromCommandLine(player.id())
                    ? player.name() + "'s Console account is unlocked."
                    : player.name() + " has no locked Console account.");
        } else if (args.containsOption(RESET_CONSOLE)) {
            KnownPlayer player = player(value(args, RESET_CONSOLE));
            System.out.println(console.resetFromCommandLine(player.id())
                    ? player.name() + "'s Console account is deleted. They can set up a new one with /console setup."
                    : player.name() + " has no Console account.");
        } else {
            return;
        }
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    private void addServer(String name, ApplicationArguments args) {
        ServerRole role = args.containsOption("role")
                ? ServerRole.valueOf(value(args, "role").toUpperCase(Locale.ROOT))
                : ServerRole.AGENT;
        String token = servers.register(name, role);
        System.out.println();
        System.out.println("Registered " + role.name().toLowerCase(Locale.ROOT) + " '" + name
                + "'. Put this token into its config, it is shown only once:");
        System.out.println(token);
    }

    private void setRole(String playerName, ApplicationArguments args) {
        String wanted = value(args, "role");
        Role role = roles.findByName(wanted).orElseThrow(() -> new IllegalArgumentException("There is no role "
                + wanted + ". Roles: " + String.join(", ", roles.all().stream().map(Role::name).toList())));
        KnownPlayer player = player(playerName);
        if (!role.owner()) {
            requireNotManager(player);
        }
        staff.assign(player.id(), role);
        System.out.println(player.name() + " is now " + role.name() + ". Servers pick this up within a minute.");
    }

    private void removeRole(String playerName) {
        KnownPlayer player = player(playerName);
        requireNotManager(player);
        staff.revoke(player.id());
        System.out.println(player.name() + " has no staff role any more.");
    }

    /** Only another Manager takes that role away, in the Console. */
    private void requireNotManager(KnownPlayer player) {
        if (staff.roleOf(player.id()).filter(Role::owner).isPresent()) {
            throw new IllegalArgumentException(player.name() + " is Manager. Only another Manager can change that, on "
                    + "the Team page of the Console. If there is none, make one first with --set-role");
        }
    }

    private KnownPlayer player(String name) {
        return players.findByName(name).orElseThrow(() -> new IllegalArgumentException(
                "Nobody called " + name + " has played on the network yet; they need to join once first"));
    }

    private static String value(ApplicationArguments args, String option) {
        List<String> values = args.getOptionValues(option);
        if (values == null || values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("--" + option + " needs exactly one value, e.g. --" + option + "=Steve");
        }
        return values.getFirst();
    }
}
