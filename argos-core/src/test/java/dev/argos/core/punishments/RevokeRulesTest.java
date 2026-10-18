package dev.argos.core.punishments;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.punishments.PunishmentRepository.StoredPunishment;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.StaffRole;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Who may take back a punishment: one level above the issuer, or the issuer within five minutes. */
class RevokeRulesTest {

    private static final Instant ISSUED = Instant.parse("2026-10-18T12:00:00Z");
    private static final Instant LATER = ISSUED.plus(Duration.ofHours(1));

    private final UUID issuer = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    void issuerCorrectsOwnPunishmentWithinFiveMinutes() {
        StoredPunishment ban = punishment(PunishmentType.BAN, StaffRole.MODERATOR);

        assertTrue(PunishmentService.mayRevoke(issuer, StaffRole.MODERATOR, ban, ISSUED.plus(Duration.ofMinutes(5))));
        assertFalse(PunishmentService.mayRevoke(issuer, StaffRole.MODERATOR, ban, ISSUED.plus(Duration.ofMinutes(6))));
    }

    @Test
    void moderatorPunishmentsNeedASeniorModerator() {
        StoredPunishment ban = punishment(PunishmentType.BAN, StaffRole.MODERATOR);

        assertFalse(PunishmentService.mayRevoke(other, StaffRole.MODERATOR, ban, LATER));
        assertTrue(PunishmentService.mayRevoke(other, StaffRole.SENIOR_MODERATOR, ban, LATER));
    }

    @Test
    void seniorModeratorPunishmentsNeedAnAdmin() {
        StoredPunishment ban = punishment(PunishmentType.BAN, StaffRole.SENIOR_MODERATOR);

        assertFalse(PunishmentService.mayRevoke(other, StaffRole.SENIOR_MODERATOR, ban, LATER));
        assertTrue(PunishmentService.mayRevoke(other, StaffRole.ADMIN, ban, LATER));
    }

    @Test
    void adminPunishmentsNeedAnotherAdmin() {
        StoredPunishment ban = punishment(PunishmentType.BAN, StaffRole.ADMIN);

        assertTrue(PunishmentService.mayRevoke(other, StaffRole.ADMIN, ban, LATER));
        assertFalse(PunishmentService.mayRevoke(issuer, StaffRole.ADMIN, ban, LATER));
        assertFalse(PunishmentService.mayRevoke(other, StaffRole.SENIOR_MODERATOR, ban, LATER));
    }

    @Test
    void seniorAdminPunishmentsAreRevokedByAnotherAdmin() {
        StoredPunishment ban = punishment(PunishmentType.BAN, StaffRole.SENIOR_ADMIN);

        assertTrue(PunishmentService.mayRevoke(other, StaffRole.ADMIN, ban, LATER));
        assertFalse(PunishmentService.mayRevoke(issuer, StaffRole.SENIOR_ADMIN, ban, LATER));
    }

    @Test
    void anySeniorModeratorLiftsASecurityBan() {
        StoredPunishment securityBan = punishment(PunishmentType.SECURITY_BAN, StaffRole.ADMIN);

        assertTrue(PunishmentService.mayRevoke(other, StaffRole.SENIOR_MODERATOR, securityBan, LATER));
        assertFalse(PunishmentService.mayRevoke(other, StaffRole.MODERATOR, securityBan, LATER));
    }

    private StoredPunishment punishment(PunishmentType type, StaffRole issuerRole) {
        return new StoredPunishment(1, UUID.randomUUID(), type, issuer, issuerRole, ISSUED, null);
    }
}
