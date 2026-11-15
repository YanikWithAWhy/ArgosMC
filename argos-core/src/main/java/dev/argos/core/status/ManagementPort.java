package dev.argos.core.status;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.web.server.ConditionalOnManagementPort;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * The management port's own additions: a short page at its root, so opening it in a browser shows where health and
 * metrics are instead of a 404, and the token check. Deliberately no {@code @ManagementContextConfiguration}: that
 * is a {@code @Configuration}, and the component scan would put both on the Console's port as well. The list in
 * {@code META-INF/spring} adds them to the management port alone.
 */
@ConditionalOnManagementPort(ManagementPortType.DIFFERENT)
class ManagementPort {

    private static final String PAGE = """
            <!doctype html>
            <html lang="en">
            <meta charset="utf-8">
            <title>Argos Core: health and metrics</title>
            <h1>Argos Core: health and metrics</h1>
            <p>This port is for monitoring. The Console is on the Core's other port.</p>
            <ul>
            <li><a href="actuator/health">actuator/health</a>: whether the Core runs and reaches its database,
            with <a href="actuator/health/liveness">liveness</a> and <a href="actuator/health/readiness">readiness</a>
            for orchestrators</li>
            <li><a href="actuator/prometheus">actuator/prometheus</a>: the metrics for Prometheus, with the token
            when one is set</li>
            </ul>
            """;

    @Bean
    RouterFunction<ServerResponse> managementIndex() {
        return RouterFunctions.route()
                .GET("/", request -> ServerResponse.ok()
                        .contentType(MediaType.TEXT_HTML)
                        .header("Content-Security-Policy", "default-src 'none'")
                        .header("X-Content-Type-Options", "nosniff")
                        .body(PAGE))
                .build();
    }

    @Bean
    ManagementTokenFilter managementTokenFilter(@Value("${argos.core.management-token:}") String token) {
        return new ManagementTokenFilter(token);
    }
}
