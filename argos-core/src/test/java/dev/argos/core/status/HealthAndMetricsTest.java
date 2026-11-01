package dev.argos.core.status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalManagementPort;

/** Health checks and Prometheus metrics, on the management port and not on the Console's. */
class HealthAndMetricsTest extends CoreIntegrationTest {

    @LocalManagementPort
    int managementPort;

    @Autowired
    CoreMetrics metrics;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void healthAndProbesAnswerOnTheManagementPortWithoutTheToken() throws Exception {
        HttpResponse<String> health = get(managementPort, "/actuator/health", null);
        assertEquals(200, health.statusCode(), health.body());
        assertTrue(health.body().contains("\"status\":\"UP\""), health.body());
        assertTrue(health.body().contains("\"db\""), "the database is part of the health: " + health.body());

        assertEquals(200, get(managementPort, "/actuator/health/liveness", null).statusCode());
        assertEquals(200, get(managementPort, "/actuator/health/readiness", null).statusCode());
    }

    @Test
    void prometheusShowsArgosNumbers() throws Exception {
        metrics.refresh();

        HttpResponse<String> scrape = get(managementPort, "/actuator/prometheus", MANAGEMENT_TOKEN);

        assertEquals(200, scrape.statusCode(), scrape.body());
        for (String name : new String[] {"argos_servers_connected", "argos_players_online", "argos_cases_open",
                "argos_appeals_open", "argos_security_bans", "argos_emergency_active", "jvm_memory_used_bytes",
                "hikaricp_connections_active"}) {
            assertTrue(scrape.body().contains(name), name + " is missing");
        }
        assertTrue(scrape.body().contains("priority=\"P1\""), "open cases are split by priority");
    }

    @Test
    void theMetricsWantTheToken() throws Exception {
        HttpResponse<String> without = get(managementPort, "/actuator/prometheus", null);
        assertEquals(401, without.statusCode());
        assertEquals("Bearer realm=\"argos-management\"", without.headers().firstValue("WWW-Authenticate").orElse(""));
        assertFalse(without.body().contains("argos_"));

        assertEquals(401, get(managementPort, "/actuator/prometheus", MANAGEMENT_TOKEN + "x").statusCode());
        assertEquals(401, get(managementPort, "/actuator/prometheus", "").statusCode());
        assertEquals(401, get(managementPort, "/actuator", null).statusCode(), "the list of endpoints, too");
        for (String path : new String[] {"/actuator/health/../prometheus", "/actuator/health/..;/prometheus",
                "/actuator/health/%2e%2e/prometheus"}) {
            HttpResponse<String> trick = get(managementPort, path, null);
            assertFalse(trick.statusCode() == 200 || trick.body().contains("argos_"), path + ": " + trick.statusCode());
        }
    }

    @Test
    void theRootOfTheManagementPortPointsToThem() throws Exception {
        HttpResponse<String> index = get(managementPort, "/", null);

        assertEquals(200, index.statusCode(), index.body());
        assertTrue(index.body().contains("href=\"actuator/health\""), index.body());
        assertTrue(index.body().contains("href=\"actuator/prometheus\""), index.body());
        assertFalse(get(port, "/", null).body().contains("Argos Core: health and metrics"), "not on the Console's port");
    }

    @Test
    void theConsolePortDoesNotServeThem() throws Exception {
        // There the address is just another page of the Console app, or a 404 when the Console is left out.
        for (String path : new String[] {"/actuator/health", "/actuator/prometheus"}) {
            HttpResponse<String> response = get(port, path, MANAGEMENT_TOKEN);
            assertFalse(response.body().contains("\"status\":\"UP\""), path);
            assertFalse(response.body().contains("argos_"), path);
            assertFalse(response.headers().firstValue("Content-Type").orElse("").contains("json")
                    && response.statusCode() == 200, path);
        }
    }

    private HttpResponse<String> get(int port, String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
