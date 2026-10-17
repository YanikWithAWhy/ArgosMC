package dev.argos.core;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import javax.sql.DataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * A real PostgreSQL started in-process, so tests and local runs need neither Docker nor an installed database.
 * One instance is shared by everything in the JVM.
 */
@TestConfiguration(proxyBeanMethods = false)
public class EmbeddedDatabaseConfiguration {

    private static EmbeddedPostgres postgres;

    @Bean
    DataSource dataSource() throws IOException {
        return database().getPostgresDatabase();
    }

    private static synchronized EmbeddedPostgres database() throws IOException {
        if (postgres == null) {
            postgres = EmbeddedPostgres.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    postgres.close();
                } catch (IOException ignored) {
                    // The JVM is exiting anyway.
                }
            }));
        }
        return postgres;
    }
}
