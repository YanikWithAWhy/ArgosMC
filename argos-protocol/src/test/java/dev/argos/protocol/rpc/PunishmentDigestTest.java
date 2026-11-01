package dev.argos.protocol.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.PunishmentType;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PunishmentDigestTest {

    private static final long AT = 1_800_000_000_000L;

    @Test
    void theSamePunishmentsInAnyOrderMatch() {
        List<PunishmentInfo> core = List.of(mute(1, null), mute(2, AT + 60_000));
        PunishmentDigest digest = PunishmentDigest.of(core, AT);

        assertEquals(2, digest.count());
        assertTrue(digest.matches(List.of(core.get(1), core.get(0))));
    }

    @Test
    void aMissingRevokeOrAChangedEndShows() {
        PunishmentDigest digest = PunishmentDigest.of(List.of(mute(2, AT + 60_000)), AT);

        assertFalse(digest.matches(List.of(mute(1, null), mute(2, AT + 60_000))), "one revoked on the Core");
        assertFalse(digest.matches(List.of(mute(2, AT + 120_000))), "a corrected length");
    }

    @Test
    void whatRanOutAtTheCoresMomentDoesNotCount() {
        PunishmentDigest digest = PunishmentDigest.of(List.of(mute(2, null)), AT);

        assertTrue(digest.matches(List.of(mute(1, AT), mute(2, null))), "the server has not dropped it yet");
    }

    private static PunishmentInfo mute(long id, Long endsAt) {
        return new PunishmentInfo(id, UUID.randomUUID(), "Player", PunishmentType.MUTE, List.of("Spam"), AT - 1_000,
                endsAt, null, null);
    }
}
