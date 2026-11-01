package dev.argos.core.console.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.staff.TestRoles;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Passkeys: added on the account page, then good for the login and for confirming actions. */
class PasskeyTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Test
    void aPasskeyLogsInOnceAndOnlyWithItsOwnKey() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        Browser browser = loggedIn(manager, secret);
        SoftAuthenticator device = new SoftAuthenticator("http://localhost:8080", "localhost");

        JsonObject options = json(browser.send("POST", "/api/account/passkeys/options", "{}"));
        JsonObject registration = new JsonObject();
        registration.addProperty("challengeId", options.get("challengeId").getAsString());
        registration.addProperty("name", "Phone");
        registration.add("credential", device.register(options.getAsJsonObject("publicKey")));
        HttpResponse<String> added = browser.send("POST", "/api/account/passkeys", registration.toString());
        assertEquals(200, added.statusCode(), added.body());
        assertTrue(added.body().contains("\"name\":\"Phone\""));

        Browser fresh = new Browser();
        JsonObject login = json(fresh.send("POST", "/api/auth/passkey/options", "{}"));
        JsonObject assertion = assertion(login, device.login(login.getAsJsonObject("publicKey")));
        HttpResponse<String> loggedIn = fresh.send("POST", "/api/auth/passkey", assertion.toString());
        assertEquals(200, loggedIn.statusCode(), loggedIn.body());
        assertEquals(200, fresh.send("GET", "/api/me", null).statusCode(), "the passkey started a session");
        assertEquals(401, new Browser().send("POST", "/api/auth/passkey", assertion.toString()).statusCode(),
                "a prompt works once");

        Browser attacker = new Browser();
        JsonObject attempt = json(attacker.send("POST", "/api/auth/passkey/options", "{}"));
        HttpResponse<String> forged = attacker.send("POST", "/api/auth/passkey",
                assertion(attempt, device.impostor().login(attempt.getAsJsonObject("publicKey"))).toString());
        assertEquals("invalid_code", code(forged), "another key under the same ID is refused");
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'console_login' AND actor_uuid = ? "
                + "AND details->>'with' = 'passkey'").param(manager.id()).query(Integer.class).single());

        jdbc.sql("UPDATE console_accounts SET status = 'LOCKED' WHERE staff_uuid = ?").param(manager.id()).update();
        JsonObject locked = json(new Browser().send("POST", "/api/auth/passkey/options", "{}"));
        Browser again = new Browser();
        assertEquals(401, again.send("POST", "/api/auth/passkey",
                assertion(locked, device.login(locked.getAsJsonObject("publicKey"))).toString()).statusCode(),
                "a locked account stays out, passkey or not");
    }

    @Test
    void aPasskeyConfirmsAnActionThatNeedsACodeEveryTime() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        Browser browser = loggedIn(manager, secret);
        SoftAuthenticator device = new SoftAuthenticator("http://localhost:8080", "localhost");
        JsonObject options = json(browser.send("POST", "/api/account/passkeys/options", "{}"));
        JsonObject registration = new JsonObject();
        registration.addProperty("challengeId", options.get("challengeId").getAsString());
        registration.add("credential", device.register(options.getAsJsonObject("publicKey")));
        assertEquals(200, browser.send("POST", "/api/account/passkeys", registration.toString()).statusCode());

        JsonObject confirm = json(browser.send("POST", "/api/auth/step-up/passkey/options", "{}"));
        String header = "passkey:" + Base64.getUrlEncoder().withoutPadding().encodeToString(
                assertion(confirm, device.login(confirm.getAsJsonObject("publicKey"))).toString()
                        .getBytes(StandardCharsets.UTF_8));
        HttpResponse<String> created = browser.send("POST", "/api/roles",
                "{\"name\":\"Passkey " + UUID.randomUUID().toString().substring(0, 6) + "\",\"permissions\":[]}", header);

        assertEquals(200, created.statusCode(), created.body());
    }

    private static JsonObject assertion(JsonObject options, JsonObject credential) {
        JsonObject request = new JsonObject();
        request.addProperty("challengeId", options.get("challengeId").getAsString());
        request.add("credential", credential);
        return request;
    }

    private static JsonObject json(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response.body());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static String code(HttpResponse<String> response) {
        return JsonParser.parseString(response.body()).getAsJsonObject().get("code").getAsString();
    }

    private Browser loggedIn(TestPlayer member, byte[] secret) throws Exception {
        Browser browser = new Browser();
        HttpResponse<String> started = browser.send("POST", "/api/auth/login",
                "{\"name\":\"" + member.name() + "\",\"password\":\"" + TestAccounts.PASSWORD + "\"}");
        String challenge = JsonParser.parseString(started.body()).getAsJsonObject().get("challenge").getAsString();
        browser.send("POST", "/api/auth/code", "{\"challenge\":\"" + challenge + "\",\"code\":\""
                + TestAccounts.code(secret, 0) + "\"}");
        return browser;
    }

    /** A browser on the Console: keeps the cookie and sends the Console's header. */
    private final class Browser {

        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        HttpResponse<String> send(String method, String path, String json) throws Exception {
            return send(method, path, json, null);
        }

        HttpResponse<String> send(String method, String path, String json, String code) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .header("X-Argos-Console", "1");
            if (code != null) {
                request.header("X-Argos-Code", code);
            }
            if (json == null) {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json));
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
