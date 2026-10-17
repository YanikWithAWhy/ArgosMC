package dev.argos.core;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Base for tests that need the running Core. All subclasses share one application context. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "argos.core.bootstrap-servers[0].name=test-lobby",
                "argos.core.bootstrap-servers[0].role=AGENT",
                "argos.core.bootstrap-servers[0].token=test-token-lobby",
                "argos.core.bootstrap-servers[1].name=test-proxy",
                "argos.core.bootstrap-servers[1].role=GATEWAY",
                "argos.core.bootstrap-servers[1].token=test-token-proxy",
        })
@Import(EmbeddedDatabaseConfiguration.class)
public abstract class CoreIntegrationTest {

    protected static final String AGENT_TOKEN = "test-token-lobby";
    protected static final String GATEWAY_TOKEN = "test-token-proxy";
}
