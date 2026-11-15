package dev.argos.core.console.auth;

import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.AuthenticationRequest;
import com.webauthn4j.data.PublicKeyCredentialParameters;
import com.webauthn4j.data.PublicKeyCredentialType;
import com.webauthn4j.data.RegistrationData;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.RegistrationRequest;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.util.exception.WebAuthnException;
import dev.argos.core.CoreProperties;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Passkeys (WebAuthn) for Console accounts. A passkey replaces password and code at the login, and a code when
 * confirming a sensitive action. Every passkey must verify the user on the device (fingerprint, face or PIN), so it
 * is two factors in one: the device, and what unlocks it. Challenges live in memory for five minutes and work once.
 */
@Component
public class Passkeys {

    static final Duration CHALLENGE_LIFETIME = Duration.ofMinutes(5);
    static final int MAX_PER_ACCOUNT = 10;
    private static final int MAX_PENDING = 5_000;
    private static final int MAX_NAME = 40;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    enum Purpose {
        REGISTER,
        LOGIN,
        CONFIRM
    }

    private record Pending(Purpose purpose, byte[] challenge, UUID staff, Instant expires) {
    }

    /** What the browser's navigator.credentials.create() sent back, Base64URL-encoded. */
    public record Attestation(String id, String attestationObject, String clientDataJSON, List<String> transports) {
    }

    /** What the browser's navigator.credentials.get() sent back, Base64URL-encoded. */
    public record Assertion(String id, String authenticatorData, String clientDataJSON, String signature,
            String userHandle) {
    }

    public record Stored(long id, String name, Instant createdAt, Instant lastUsedAt) {
    }

    private final WebAuthnManager manager = WebAuthnManager.createNonStrictWebAuthnManager();
    private final AttestedCredentialDataConverter credentials = new AttestedCredentialDataConverter(new ObjectConverter());
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final JdbcClient jdbc;
    private final ConsoleKey key;
    private final String rpId;
    private final Origin origin;

    Passkeys(JdbcClient jdbc, ConsoleKey key, CoreProperties properties) {
        this.jdbc = jdbc;
        this.key = key;
        URI url = properties.console().publicUrl();
        this.rpId = url.getHost();
        this.origin = new Origin(url.getScheme() + "://" + url.getHost() + (url.getPort() == -1 ? "" : ":" + url.getPort()));
    }

    /** For navigator.credentials.create(): a new passkey for this account, which may not have one of these already. */
    Map<String, Object> registrationOptions(UUID staff, String name) {
        if (count(staff) >= MAX_PER_ACCOUNT) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "An account can have at most " + MAX_PER_ACCOUNT
                    + " passkeys; remove one first");
        }
        String challengeId = remember(Purpose.REGISTER, staff);
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("challenge", ENCODER.encodeToString(pending.get(challengeId).challenge()));
        options.put("rp", Map.of("id", rpId, "name", "Argos Console"));
        options.put("user", Map.of("id", ENCODER.encodeToString(handle(staff)), "name", name, "displayName", name));
        options.put("pubKeyCredParams", List.of(algorithm(-7), algorithm(-8), algorithm(-257)));
        options.put("timeout", CHALLENGE_LIFETIME.toMillis());
        options.put("attestation", "none");
        options.put("authenticatorSelection", Map.of("residentKey", "required", "requireResidentKey", true,
                "userVerification", "required"));
        options.put("excludeCredentials", credentialIds(staff).stream()
                .map(id -> Map.of("type", "public-key", "id", ENCODER.encodeToString(id))).toList());
        return Map.of("challengeId", challengeId, "publicKey", options);
    }

    /** Checks and stores a new passkey. */
    long register(UUID staff, String challengeId, String name, Attestation attestation) {
        Pending challenge = take(challengeId, Purpose.REGISTER, staff);
        String cleanName = name == null || name.isBlank() ? "Passkey" : name.strip();
        if (cleanName.length() > MAX_NAME) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep the name under " + MAX_NAME + " characters");
        }
        RegistrationData data;
        try {
            Set<String> transports = attestation.transports() == null ? null : new HashSet<>(attestation.transports());
            data = manager.verify(new RegistrationRequest(decode(attestation.attestationObject()),
                    decode(attestation.clientDataJSON()), transports), new RegistrationParameters(server(challenge),
                    List.of(new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.ES256),
                            new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.EdDSA),
                            new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.RS256)),
                    true, true));
        } catch (WebAuthnException | IllegalArgumentException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Could not check the passkey. Try again.");
        }
        AttestedCredentialData credential = data.getAttestationObject().getAuthenticatorData().getAttestedCredentialData();
        try {
            return jdbc.sql("""
                    INSERT INTO console_passkeys (staff_uuid, credential_id, credential, sign_count, name)
                    VALUES (?, ?, ?, ?, ?) RETURNING id
                    """)
                    .params(staff, credential.getCredentialId(), credentials.convert(credential),
                            data.getAttestationObject().getAuthenticatorData().getSignCount(), cleanName)
                    .query(Long.class)
                    .single();
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "This passkey is registered already");
        }
    }

    /**
     * For navigator.credentials.get(). At the login nobody is known yet, so the device offers its passkeys for this
     * site; to confirm an action, only the account's own passkeys are allowed.
     *
     * @param staff {@code null} at the login
     */
    Map<String, Object> assertionOptions(UUID staff) {
        String challengeId = remember(staff == null ? Purpose.LOGIN : Purpose.CONFIRM, staff);
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("challenge", ENCODER.encodeToString(pending.get(challengeId).challenge()));
        options.put("rpId", rpId);
        options.put("timeout", CHALLENGE_LIFETIME.toMillis());
        options.put("userVerification", "required");
        options.put("allowCredentials", staff == null ? List.of() : credentialIds(staff).stream()
                .map(id -> Map.of("type", "public-key", "id", ENCODER.encodeToString(id))).toList());
        return Map.of("challengeId", challengeId, "publicKey", options);
    }

    /** @return the account the passkey belongs to */
    UUID verifyLogin(String challengeId, Assertion assertion) {
        return verify(take(challengeId, Purpose.LOGIN, null), assertion, null);
    }

    /** Whether the account's own passkey signed the challenge. */
    void verifyFor(UUID staff, String challengeId, Assertion assertion) {
        verify(take(challengeId, Purpose.CONFIRM, staff), assertion, staff);
    }

    boolean any(UUID staff) {
        return count(staff) > 0;
    }

    List<Stored> list(UUID staff) {
        return jdbc.sql("""
                SELECT id, name, created_at, last_used_at FROM console_passkeys WHERE staff_uuid = ? ORDER BY id
                """)
                .param(staff)
                .query((rs, row) -> new Stored(rs.getLong("id"), rs.getString("name"), Sql.instant(rs, "created_at"),
                        Sql.instant(rs, "last_used_at")))
                .list();
    }

    Optional<String> delete(UUID staff, long id) {
        return jdbc.sql("DELETE FROM console_passkeys WHERE id = ? AND staff_uuid = ? RETURNING name")
                .params(id, staff)
                .query(String.class)
                .optional();
    }

    private UUID verify(Pending challenge, Assertion assertion, UUID expected) {
        if (assertion == null || assertion.id() == null) {
            throw failed();
        }
        byte[] credentialId = decode(assertion.id());
        record Row(long id, UUID staff, byte[] credential, long signCount) {
        }
        Row row = jdbc.sql("SELECT id, staff_uuid, credential, sign_count FROM console_passkeys WHERE credential_id = ?")
                .param(credentialId)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getObject("staff_uuid", UUID.class),
                        rs.getBytes("credential"), rs.getLong("sign_count")))
                .optional()
                .orElseThrow(Passkeys::failed);
        if (expected != null && !expected.equals(row.staff())) {
            throw failed();
        }
        byte[] userHandle = assertion.userHandle() == null || assertion.userHandle().isEmpty() ? null
                : decode(assertion.userHandle());
        if (userHandle != null && !Arrays.equals(userHandle, handle(row.staff()))) {
            throw failed();
        }
        AuthenticationData data;
        try {
            AttestedCredentialData credential = credentials.convert(row.credential());
            data = manager.verify(new AuthenticationRequest(credentialId, userHandle, decode(assertion.authenticatorData()),
                    decode(assertion.clientDataJSON()), null, decode(assertion.signature())),
                    new AuthenticationParameters(server(challenge), new CredentialRecordImpl(new NoneAttestationStatement(),
                            null, null, null, row.signCount(), credential, null, null, null, null), null, true, true));
        } catch (WebAuthnException | IllegalArgumentException e) {
            throw failed();
        }
        jdbc.sql("UPDATE console_passkeys SET sign_count = ?, last_used_at = now() WHERE id = ?")
                .params(data.getAuthenticatorData().getSignCount(), row.id())
                .update();
        return row.staff();
    }

    private String remember(Purpose purpose, UUID staff) {
        Instant now = Instant.now();
        if (pending.size() >= MAX_PENDING) {
            pending.values().removeIf(p -> p.expires().isBefore(now));
            if (pending.size() >= MAX_PENDING) {
                throw new RequestException(ConsoleErrors.THROTTLED, "Too many logins at once. Try again in a minute.");
            }
        }
        byte[] challenge = new byte[32];
        random.nextBytes(challenge);
        byte[] id = new byte[16];
        random.nextBytes(id);
        String challengeId = ENCODER.encodeToString(id);
        pending.put(challengeId, new Pending(purpose, challenge, staff, now.plus(CHALLENGE_LIFETIME)));
        return challengeId;
    }

    /** A challenge works once, for what it was made for, for whom it was made. */
    private Pending take(String challengeId, Purpose purpose, UUID staff) {
        Pending challenge = challengeId == null ? null : pending.remove(challengeId);
        if (challenge == null || challenge.purpose() != purpose || challenge.expires().isBefore(Instant.now())
                || (staff != null && !staff.equals(challenge.staff()))) {
            throw new RequestException(ConsoleErrors.UNAUTHENTICATED, "The passkey prompt expired. Try again.");
        }
        return challenge;
    }

    private ServerProperty server(Pending challenge) {
        return ServerProperty.builder().origin(origin).rpId(rpId).challenge(new DefaultChallenge(challenge.challenge()))
                .build();
    }

    /** The account's WebAuthn user ID: stable, and saying nothing about who it is. */
    byte[] handle(UUID staff) {
        return Arrays.copyOf(HexFormat.of().parseHex(key.mac("passkey-user:" + staff)), 32);
    }

    private List<byte[]> credentialIds(UUID staff) {
        return new ArrayList<>(jdbc.sql("SELECT credential_id FROM console_passkeys WHERE staff_uuid = ?")
                .param(staff)
                .query((rs, row) -> rs.getBytes("credential_id"))
                .list());
    }

    private int count(UUID staff) {
        return jdbc.sql("SELECT count(*) FROM console_passkeys WHERE staff_uuid = ?").param(staff)
                .query(Integer.class).single();
    }

    private static Map<String, Object> algorithm(int alg) {
        return Map.of("type", "public-key", "alg", alg);
    }

    private static byte[] decode(String value) {
        if (value == null) {
            throw new IllegalArgumentException("missing");
        }
        return DECODER.decode(value);
    }

    private static RequestException failed() {
        return new RequestException(ConsoleErrors.INVALID_CODE, "This passkey could not be confirmed");
    }
}
