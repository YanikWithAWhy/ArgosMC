package dev.argos.core;

import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
 *
 * <p>Before it starts, it stops and removes the databases earlier runs left behind (see {@link LeftoverDatabases}),
 * and its own data folder goes into the library's working folder, where those leftovers are looked for.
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
            Path temp = Path.of(System.getProperty("java.io.tmpdir"));
            // The library's working folder, where it unpacks the binaries and looks for old data folders.
            Path working = Path.of(System.getProperty("ot.epg.working-dir", temp.resolve("embedded-pg").toString()));
            Files.createDirectories(working);
            // Earlier versions put data folders straight into the temp folder; look there too.
            LeftoverDatabases.clean(working, List.of(working, temp));
            postgres = EmbeddedPostgres.builder()
                    .setDataDirectory(Files.createTempDirectory(working, "epg"))
                    .setCleanDataDirectory(true)
                    .start();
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
