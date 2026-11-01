package dev.argos.core.console.auth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.webauthn4j.converter.AttestationObjectConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.attestation.AttestationObject;
import com.webauthn4j.data.attestation.authenticator.AAGUID;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.authenticator.AuthenticatorData;
import com.webauthn4j.data.attestation.authenticator.EC2COSEKey;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/**
 * A passkey device for tests: makes an EC P-256 key, answers registration and login prompts as a browser would hand
 * them to the Core, and signs with the key. It always reports that it verified the user.
 */
public final class SoftAuthenticator {

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final KeyPair keys;
    private final byte[] credentialId = new byte[32];
    private final String origin;
    private final String rpId;
    private byte[] userHandle;
    private int counter;

    public SoftAuthenticator(String origin, String rpId) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        this.keys = generator.generateKeyPair();
        new SecureRandom().nextBytes(credentialId);
        this.origin = origin;
        this.rpId = rpId;
    }

    /** The answer to navigator.credentials.create() with these options. */
    public JsonObject register(JsonObject publicKey) throws Exception {
        userHandle = DECODER.decode(publicKey.getAsJsonObject("user").get("id").getAsString());
        byte[] clientData = clientData("webauthn.create", publicKey.get("challenge").getAsString());
        AttestedCredentialData credential = new AttestedCredentialData(AAGUID.ZERO, credentialId,
                EC2COSEKey.create((ECPublicKey) keys.getPublic(), COSEAlgorithmIdentifier.ES256));
        AuthenticatorData<com.webauthn4j.data.extension.authenticator.RegistrationExtensionAuthenticatorOutput> data =
                new AuthenticatorData<>(sha256(rpId.getBytes(StandardCharsets.UTF_8)), (byte) 0x45, counter, credential);
        byte[] attestation = new AttestationObjectConverter(new ObjectConverter())
                .convertToBytes(new AttestationObject(data, new NoneAttestationStatement()));
        JsonObject result = new JsonObject();
        result.addProperty("id", ENCODER.encodeToString(credentialId));
        result.addProperty("attestationObject", ENCODER.encodeToString(attestation));
        result.addProperty("clientDataJSON", ENCODER.encodeToString(clientData));
        JsonArray transports = new JsonArray();
        transports.add("internal");
        result.add("transports", transports);
        return result;
    }

    /** The answer to navigator.credentials.get() with these options. */
    public JsonObject login(JsonObject publicKey) throws Exception {
        counter++;
        byte[] clientData = clientData("webauthn.get", publicKey.get("challenge").getAsString());
        byte[] authenticatorData = ByteBuffer.allocate(37).put(sha256(rpId.getBytes(StandardCharsets.UTF_8)))
                .put((byte) 0x05).putInt(counter).array();
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(keys.getPrivate());
        signature.update(authenticatorData);
        signature.update(sha256(clientData));
        JsonObject result = new JsonObject();
        result.addProperty("id", ENCODER.encodeToString(credentialId));
        result.addProperty("authenticatorData", ENCODER.encodeToString(authenticatorData));
        result.addProperty("clientDataJSON", ENCODER.encodeToString(clientData));
        result.addProperty("signature", ENCODER.encodeToString(signature.sign()));
        result.addProperty("userHandle", userHandle == null ? null : ENCODER.encodeToString(userHandle));
        return result;
    }

    /** Another device's signature under this device's credential ID, as an attacker would try. */
    public SoftAuthenticator impostor() throws Exception {
        SoftAuthenticator other = new SoftAuthenticator(origin, rpId);
        System.arraycopy(credentialId, 0, other.credentialId, 0, credentialId.length);
        other.userHandle = userHandle;
        other.counter = counter + 5;
        return other;
    }

    private byte[] clientData(String type, String challenge) {
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        json.addProperty("challenge", challenge);
        json.addProperty("origin", origin);
        json.addProperty("crossOrigin", false);
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }
}
