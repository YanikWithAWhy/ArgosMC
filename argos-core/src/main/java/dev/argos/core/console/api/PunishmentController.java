package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.punishments.PunishmentPublisher;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.RevokeRequest;
import java.util.Locale;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** All punishments, and revoking them by the same rules as in game. */
@RestController
@RequestMapping("/api/punishments")
class PunishmentController {

    private final PunishmentQueries queries;
    private final PunishmentService service;
    private final PunishmentPublisher publisher;
    private final Access access;

    PunishmentController(PunishmentQueries queries, PunishmentService service, PunishmentPublisher publisher,
            Access access) {
        this.queries = queries;
        this.service = service;
        this.publisher = publisher;
        this.access = access;
    }

    record RevokeBody(String reason) {
    }

    @GetMapping
    Views.Page<Views.PunishmentRow> list(ConsoleUser user, @RequestParam(defaultValue = "active") String filter,
            @RequestParam(required = false) PunishmentType type, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page) {
        access.require(user, Permission.CASES_VIEW);
        return queries.list(user, PunishmentQueries.Filter.valueOf(filter.toUpperCase(Locale.ROOT)), type, q, page);
    }

    @PostMapping("/{id}/revoke")
    void revoke(ConsoleUser user, @PathVariable long id, @RequestBody RevokeBody body) {
        access.require(user, null);
        PunishmentInfo revoked = service.revoke(new RevokeRequest(user.id(), id, body.reason()));
        publisher.revoked(user.name(), revoked);
    }
}
