package dev.argos.core;

import org.springframework.boot.SpringApplication;

/**
 * Starts a Core for the load test: {@code ./gradlew :argos-core:loadTestCore}, then the simulator with
 * {@code ./gradlew :argos-loadtest:run}. Embedded PostgreSQL (empty on every start), port 8090, and the simulated
 * servers from {@link LoadTestServers}; see {@code application-loadtest.yml}.
 */
public class LoadTestCoreApplication {

    public static void main(String[] args) {
        System.setProperty("spring.profiles.active", "loadtest");
        SpringApplication.from(ArgosCoreApplication::main)
                .with(EmbeddedDatabaseConfiguration.class, LoadTestServers.class)
                .run(args);
    }
}
