package dev.argos.core.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Screenshots and clip links at a case, through the Console's API. */
class EvidenceTest extends CoreIntegrationTest {

    @Autowired
    CaseRepository cases;

    @Autowired
    TestAccounts accounts;

    @Test
    void aScreenshotIsCleanedStoredAndServedAsAPictureOnly() throws Exception {
        Browser moderator = loggedIn(TestRoles.MODERATOR);
        Browser other = loggedIn(TestRoles.MODERATOR);
        long caseId = cases.openOrCreate(player("Evd").id());
        byte[] upload = concat(png(), "<script>alert(1)</script>".getBytes(StandardCharsets.US_ASCII));

        HttpResponse<String> added = moderator.upload("/api/cases/" + caseId + "/evidence", "shot.png", upload,
                "Fly hack over the spawn");

        assertEquals(200, added.statusCode(), added.body());
        JsonObject item = JsonParser.parseString(added.body()).getAsJsonArray().get(0).getAsJsonObject();
        assertEquals("IMAGE", item.get("kind").getAsString());
        assertEquals("Fly hack over the spawn", item.get("caption").getAsString());
        long id = item.get("id").getAsLong();

        HttpResponse<byte[]> image = moderator.bytes("/api/cases/" + caseId + "/evidence/" + id + "/image");
        assertEquals(200, image.statusCode());
        assertEquals("image/png", image.headers().firstValue("Content-Type").orElse(""));
        assertEquals("nosniff", image.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(image.headers().firstValue("Content-Security-Policy").orElse("").contains("sandbox"));
        assertFalse(new String(image.body(), StandardCharsets.ISO_8859_1).contains("script"));

        HttpResponse<String> refused = other.send("DELETE", "/api/cases/" + caseId + "/evidence/" + id, null);
        assertEquals(403, refused.statusCode(), "only whoever added it, or who may hand cases over");
        assertEquals(200, moderator.send("DELETE", "/api/cases/" + caseId + "/evidence/" + id, null).statusCode());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'evidence_removed' AND actor_uuid = ?")
                .param(moderator.id).query(Integer.class).single());
    }

    @Test
    void htmlDisguisedAsAPictureAndUnknownLinksAreRefused() throws Exception {
        Browser moderator = loggedIn(TestRoles.MODERATOR);
        long caseId = cases.openOrCreate(player("Evd").id());

        HttpResponse<String> html = moderator.upload("/api/cases/" + caseId + "/evidence", "shot.png",
                "<html><body onload=alert(1)>".getBytes(StandardCharsets.US_ASCII), null);
        assertEquals(400, html.statusCode(), html.body());

        HttpResponse<String> evil = moderator.send("POST", "/api/cases/" + caseId + "/evidence/link",
                "{\"url\":\"https://evil.example/clip\"}");
        assertEquals(400, evil.statusCode());
        HttpResponse<String> clip = moderator.send("POST", "/api/cases/" + caseId + "/evidence/link",
                "{\"url\":\"https://youtu.be/dQw4w9WgXcQ?si=x\",\"caption\":\"Recording by the reporter\"}");
        assertEquals(200, clip.statusCode(), clip.body());
        JsonArray items = JsonParser.parseString(clip.body()).getAsJsonArray();
        JsonObject link = items.get(items.size() - 1).getAsJsonObject();
        assertEquals("youtube", link.get("provider").getAsString());
        assertEquals("dQw4w9WgXcQ", link.get("videoId").getAsString());

        assertEquals(403, loggedIn(TestRoles.SUPPORTER).send("POST", "/api/cases/" + caseId + "/evidence/link",
                "{\"url\":\"https://youtu.be/dQw4w9WgXcQ\"}").statusCode(), "supporters only look");
    }

    private static byte[] png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    private Browser loggedIn(Role role) throws Exception {
        TestPlayer member = staffMember(role);
        byte[] secret = accounts.createActive(member.id());
        Browser browser = new Browser(member.id());
        HttpResponse<String> started = browser.send("POST", "/api/auth/login",
                "{\"name\":\"" + member.name() + "\",\"password\":\"" + TestAccounts.PASSWORD + "\"}");
        String challenge = JsonParser.parseString(started.body()).getAsJsonObject().get("challenge").getAsString();
        browser.send("POST", "/api/auth/code", "{\"challenge\":\"" + challenge + "\",\"code\":\""
                + TestAccounts.code(secret, 0) + "\"}");
        return browser;
    }

    /** A logged-in Console: keeps the cookie and sends the Console's header. */
    private final class Browser {

        final UUID id;
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        Browser(UUID id) {
            this.id = id;
        }

        HttpResponse<String> send(String method, String path, String json) throws Exception {
            HttpRequest.Builder request = request(path);
            if (json == null) {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json));
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> upload(String path, String fileName, byte[] content, String caption) throws Exception {
            String boundary = "argos" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            if (caption != null) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"caption\"\r\n\r\n" + caption
                        + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + fileName
                    + "\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(content);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return http.send(request(path).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<byte[]> bytes(String path) throws Exception {
            return http.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        }

        private HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("X-Argos-Console", "1");
        }
    }
}
