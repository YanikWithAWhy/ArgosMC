package dev.argos.protocol.rpc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;

/**
 * A fingerprint of the bans and mutes in force at one moment, which the Core sends now and then: a server whose own
 * copy gives a different one missed a push and fetches the whole list again. Both sides count the same punishments
 * at the Core's moment, so clocks that differ a little do not matter.
 *
 * @param at the Core's time, epoch milliseconds
 * @param hash over the ids and end times, in the order of the ids
 */
public record PunishmentDigest(long at, int count, String hash) {

    public static PunishmentDigest of(Collection<PunishmentInfo> punishments, long at) {
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (PunishmentInfo punishment : punishments.stream().sorted((a, b) -> Long.compare(a.id(), b.id())).toList()) {
            if (punishment.isActive(at)) {
                text.append(punishment.id()).append(':').append(punishment.endsAt()).append(';');
                count++;
            }
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return new PunishmentDigest(at, count, HexFormat.of().formatHex(digest, 0, 16));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Whether this copy holds the same punishments as the one the digest was made from. */
    public boolean matches(Collection<PunishmentInfo> punishments) {
        return equals(of(punishments, at));
    }
}
