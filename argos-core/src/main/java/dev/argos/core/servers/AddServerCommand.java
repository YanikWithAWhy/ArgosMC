package dev.argos.core.servers;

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
 * Registers a server from the command line and prints its token, until the Console can do this:
 * {@code java -jar argos-core.jar --add-server=lobby --role=agent}.
 */
@Component
public class AddServerCommand implements ApplicationRunner {

    private static final String OPTION = "add-server";

    private final ServerRegistry registry;
    private final ConfigurableApplicationContext context;

    AddServerCommand(ServerRegistry registry, ConfigurableApplicationContext context) {
        this.registry = registry;
        this.context = context;
    }

    public static boolean isRequested(String[] args) {
        return Arrays.stream(args).anyMatch(arg -> arg.startsWith("--" + OPTION));
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption(OPTION)) {
            return;
        }
        String name = value(args, OPTION);
        ServerRole role = args.containsOption("role")
                ? ServerRole.valueOf(value(args, "role").toUpperCase(Locale.ROOT))
                : ServerRole.AGENT;
        String token = registry.register(name, role);

        System.out.println();
        System.out.println("Registered " + role.name().toLowerCase(Locale.ROOT) + " '" + name
                + "'. Put this token into its config, it is shown only once:");
        System.out.println(token);
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    private static String value(ApplicationArguments args, String option) {
        List<String> values = args.getOptionValues(option);
        if (values == null || values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("--" + option + " needs exactly one value, e.g. --" + option + "=lobby");
        }
        return values.getFirst();
    }
}
