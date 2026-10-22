package dev.argos.core.punishments;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.punishments.PunishmentRepository.StoredPunishment;
import dev.argos.core.staff.Role;
import dev.argos.protocol.PunishmentType;
import dev.argos.core.staff.TestRoles;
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
        StoredPunishment ban = punishment(PunishmentType.BAN, TestRoles.MODERATOR);

        assertTrue(PunishmentService.mayRevoke(issuer, TestRoles.MODERATOR, ban, ISSUED.plus(Duration.ofMinutes(5))));
        assertFalse(PunishmentService.mayRevoke(issuer, TestRoles.MODERATOR, ban, ISSUED.plus(Duration.ofMinutes(6))));
    }

    @Test
    void moderatorPunishmentsNeedASeniorModerator() {
        StoredPunishment ban = punishment(PunishmentType.BAN, TestRoles.MODERATOR);

        assertFalse(PunishmentService.mayRevoke(other, TestRoles.MODERATOR, ban, LATER));
        assertTrue(PunishmentService.mayRevoke(other, TestRoles.SENIOR_MODERATOR, ban, LATER));
    }

    @Test
    void seniorModeratorPunishmentsNeedAnAdmin() {
        StoredPunishment ban = punishment(PunishmentType.BAN, TestRoles.SENIOR_MODERATOR);

        assertFalse(PunishmentService.mayRevoke(other, TestRoles.SENIOR_MODERATOR, ban, LATER));
        assertTrue(PunishmentService.mayRevoke(other, TestRoles.ADMIN, ban, LATER));
    }

    @Test
    void adminPunishmentsNeedAnotherAdmin() {
        StoredPunishment ban = punishment(PunishmentType.BAN, TestRoles.ADMIN);

        assertTrue(PunishmentService.mayRevoke(other, TestRoles.ADMIN, ban, LATER));
        assertFalse(PunishmentService.mayRevoke(issuer, TestRoles.ADMIN, ban, LATER));
        assertFalse(PunishmentService.mayRevoke(other, TestRoles.SENIOR_MODERATOR, ban, LATER));
    }

    @Test
    void managerPunishmentsAreRevokedByAnotherAdmin() {
        StoredPunishment ban = punishment(PunishmentType.BAN, TestRoles.MANAGER);

        assertTrue(PunishmentService.mayRevoke(other, TestRoles.ADMIN, ban, LATER));
        assertFalse(PunishmentService.mayRevoke(issuer, TestRoles.MANAGER, ban, LATER));
    }

    @Test
    void anySeniorModeratorLiftsASecurityBan() {
        StoredPunishment securityBan = punishment(PunishmentType.SECURITY_BAN, TestRoles.ADMIN);

        assertTrue(PunishmentService.mayRevoke(other, TestRoles.SENIOR_MODERATOR, securityBan, LATER));
        assertFalse(PunishmentService.mayRevoke(other, TestRoles.MODERATOR, securityBan, LATER));
    }

    private StoredPunishment punishment(PunishmentType type, Role issuerRole) {
        return new StoredPunishment(1, UUID.randomUUID(), type, issuer, issuerRole.effectiveRank(), ISSUED, null);
    }
}
