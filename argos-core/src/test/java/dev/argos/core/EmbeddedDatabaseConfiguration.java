package dev.argos.core;

import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import javax.sql.DataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * A real PostgreSQL started in-process, so tests and local runs need neither Docker nor an installed database.
 * One instance is shared by everything in the JVM.
 *
 * <p>Connections go through a pool, as in production: the embedded database's own data source opens a new
 * connection for every transaction, which on Windows costs a new server process and up to a few hundred
 * milliseconds, and would make the load test measure that instead of Argos.
 */
@TestConfiguration(proxyBeanMethods = false)
public class EmbeddedDatabaseConfiguration {

    private static EmbeddedPostgres postgres;

    @Bean(destroyMethod = "close")
    DataSource dataSource() throws IOException {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(database().getJdbcUrl("postgres", "postgres"));
        pool.setUsername("postgres");
        pool.setPoolName("embedded");
        return pool;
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
