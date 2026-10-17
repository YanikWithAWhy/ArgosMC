package dev.argos.core;

import org.springframework.boot.SpringApplication;

/**
 * Starts the Core for the local test network: {@code ./gradlew :argos-core:bootTestRun}.
 *
 * <p>Uses an embedded PostgreSQL (data is gone after a restart) and registers the servers from
 * {@code application-dev.yml}, whose tokens match the configs in {@code dev/}.
 */
public class TestArgosCoreApplication {

    public static void main(String[] args) {
        System.setProperty("spring.profiles.active", "dev");
        SpringApplication.from(ArgosCoreApplication::main)
                .with(EmbeddedDatabaseConfiguration.class)
                .run(args);
    }
}
