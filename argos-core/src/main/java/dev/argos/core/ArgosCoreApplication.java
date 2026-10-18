package dev.argos.core;

import dev.argos.core.cli.CommandLineTools;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class ArgosCoreApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(ArgosCoreApplication.class);
        if (CommandLineTools.isRequested(args)) {
            application.setWebApplicationType(WebApplicationType.NONE);
        }
        application.run(args);
    }
}
