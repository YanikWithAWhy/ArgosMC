package dev.argos.core.punishments;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.common.CoreClient;
import dev.argos.common.PunishmentCache;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.QuickMuteRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** A server that missed a push catches up with the next digest. */
class PunishmentResyncTest extends CoreIntegrationTest {

    @Autowired
    PunishmentService punishments;

    @Autowired
    PunishmentPublisher publisher;

    @Test
    void aMuteLiftedWithoutTellingTheServerIsDroppedAfterTheDigest() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Mut");
        long mute = punishments.quickMute(new QuickMuteRequest(moderator.id(), target.name(), 30, "spam")).id();
        RecordingLogger logger = new RecordingLogger();
        PunishmentCache cache = new PunishmentCache(null, logger);
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, logger);
        cache.bind(agent);
        agent.start();
        // The list after the Welcome has the mute.
        awaitUntil(() -> cache.mute(target.id(), System.currentTimeMillis()).isPresent());

        // Lifted in the database only, as when the push after the commit failed.
        jdbc.sql("UPDATE punishments SET revoked_at = now(), revoked_by = ? WHERE id = ?")
                .params(moderator.id(), mute).update();
        assertTrue(cache.mute(target.id(), System.currentTimeMillis()).isPresent(), "the server does not know yet");

        publisher.sendDigest();

        awaitUntil(() -> cache.mute(target.id(), System.currentTimeMillis()).isEmpty());
    }
}
