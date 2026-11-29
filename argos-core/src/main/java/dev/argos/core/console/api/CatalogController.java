package dev.argos.core.console.api;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.punishments.CatalogReason;
import dev.argos.core.punishments.PunishmentCatalog;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The punishment catalogue. Everyone sees it; Managers change it. Each level of a reason says what follows
 * that offence, so a reason can start with a warning and end with a ban. Reasons are never deleted, because past
 * punishments refer to them; they are switched off instead. Changes apply to the next punishment at once.
 */
@RestController
@RequestMapping("/api/catalog")
class CatalogController {

    private static final Pattern CODE = Pattern.compile("[a-z0-9_]{2,32}");
    private static final Pattern ICON = Pattern.compile("[a-z0-9-]{1,40}");
    private static final int MAX_LEVELS = 10;
    private static final Gson GSON = new Gson();

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final Access access;

    CatalogController(JdbcClient jdbc, AuditLog audit, Access access) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.access = access;
    }

    /** @param levels one per offence; durations as ISO-8601 like {@code P30D} or {@code PT12H}, or {@code permanent} */
    /**
     * @param anticheat a justified verdict with this reason confirms the anticheat flags of the case
     * @param banWave a justified verdict with this reason waits for the next ban wave
     */
    record ReasonBody(String code, String name, String icon, List<Views.Level> levels, String description,
            Integer sortOrder, Boolean active, Boolean anticheat, Boolean banWave) {
    }

    @GetMapping
    List<Views.CatalogReason> list(ConsoleUser user) {
        access.require(user, null);
        return jdbc.sql("""
                SELECT id, code, name, icon, levels, description, sort_order, active, anticheat, ban_wave
                FROM punishment_reasons ORDER BY active DESC, sort_order, code
                """)
                .query((rs, row) -> new Views.CatalogReason(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("icon"),
                        PunishmentCatalog.levels(rs.getString("levels")).stream()
                                .map(level -> new Views.Level(level.kind(), level.duration()))
                                .toList(),
                        rs.getString("description"), rs.getInt("sort_order"), rs.getBoolean("active"),
                        rs.getBoolean("anticheat"), rs.getBoolean("ban_wave")))
                .list();
    }

    @PostMapping
    @Transactional
    List<Views.CatalogReason> create(ConsoleUser user, @RequestBody ReasonBody body) {
        access.requireStepUp(user, Permission.CATALOG_EDIT);
        String code = body.code() == null ? "" : body.code().strip().toLowerCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "The code is what staff type in game: 2 to 32 lowercase letters, digits or _");
        }
        Validated reason = validate(body);
        try {
            jdbc.sql("""
                    INSERT INTO punishment_reasons (code, name, icon, levels, description, sort_order, active,
                                                    anticheat, ban_wave)
                    VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?)
                    """)
                    .params(code, reason.name(), reason.icon(), reason.levelsJson(), reason.description(), reason.sortOrder(),
                            body.active() == null || body.active(), Boolean.TRUE.equals(body.anticheat()),
                            Boolean.TRUE.equals(body.banWave()))
                    .update();
        } catch (DuplicateKeyException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "There is a reason with the code " + code + " already");
        }
        record(user, "catalog_created", code, reason, body);
        return list(user);
    }

    /** The code stays as it is: staff know it by heart, and old punishments refer to it. */
    @PutMapping("/{id}")
    @Transactional
    List<Views.CatalogReason> update(ConsoleUser user, @PathVariable long id, @RequestBody ReasonBody body) {
        access.requireStepUp(user, Permission.CATALOG_EDIT);
        Validated reason = validate(body);
        String code = jdbc.sql("""
                UPDATE punishment_reasons SET name = ?, icon = ?, levels = ?::jsonb, description = ?, sort_order = ?,
                                              active = ?, anticheat = ?, ban_wave = ?
                WHERE id = ? RETURNING code
                """)
                .params(reason.name(), reason.icon(), reason.levelsJson(), reason.description(), reason.sortOrder(),
                        body.active() == null || body.active(), Boolean.TRUE.equals(body.anticheat()),
                        Boolean.TRUE.equals(body.banWave()), id)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such reason"));
        record(user, "catalog_updated", code, reason, body);
        return list(user);
    }

    private record Validated(String name, String icon, List<CatalogReason.Level> levels, String description,
            int sortOrder) {

        String levelsJson() {
            JsonArray array = new JsonArray();
            for (CatalogReason.Level level : levels) {
                JsonObject object = new JsonObject();
                object.addProperty("kind", level.kind().name());
                if (level.duration() != null) {
                    object.addProperty("duration", level.duration());
                }
                array.add(object);
            }
            return GSON.toJson(array);
        }

        String summary() {
            return levels.stream()
                    .map(level -> level.kind() == CatalogReason.Kind.WARN ? "warning"
                            : level.kind().name().toLowerCase(Locale.ROOT) + " " + level.duration())
                    .collect(Collectors.joining(", "));
        }
    }

    private static Validated validate(ReasonBody body) {
        if (body.name() == null || body.name().isBlank() || body.name().strip().length() > 64) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give the reason a name of up to 64 characters; "
                    + "players see it");
        }
        List<Views.Level> given = body.levels() == null ? List.of() : body.levels();
        if (given.isEmpty() || given.size() > MAX_LEVELS) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give 1 to " + MAX_LEVELS + " levels");
        }
        List<CatalogReason.Level> levels = given.stream().map(CatalogController::level).toList();
        String description = body.description() == null || body.description().isBlank() ? null : body.description().strip();
        if (description != null && description.length() > 500) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep the description under 500 characters");
        }
        String icon = body.icon() == null || body.icon().isBlank() ? null : body.icon().strip();
        if (icon != null && !ICON.matcher(icon).matches()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose one of the icons");
        }
        return new Validated(body.name().strip(), icon, levels, description,
                body.sortOrder() == null ? 0 : body.sortOrder());
    }

    private static CatalogReason.Level level(Views.Level level) {
        if (level == null || level.kind() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Every level needs a kind: warning, mute or ban");
        }
        if (level.kind() == CatalogReason.Kind.WARN) {
            return new CatalogReason.Level(CatalogReason.Kind.WARN, null);
        }
        String duration = level.duration() == null ? "" : level.duration().strip();
        if (duration.equalsIgnoreCase("permanent")) {
            return new CatalogReason.Level(level.kind(), "permanent");
        }
        try {
            Duration parsed = Duration.parse(duration);
            if (parsed.isNegative() || parsed.isZero()) {
                throw new DateTimeParseException("not positive", duration, 0);
            }
        } catch (DateTimeParseException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "'" + duration + "' is not a duration like "
                    + "P30D (30 days) or PT12H (12 hours)");
        }
        return new CatalogReason.Level(level.kind(), duration.toUpperCase(Locale.ROOT));
    }

    private void record(ConsoleUser user, String action, String code, Validated reason, ReasonBody body) {
        JsonObject details = new JsonObject();
        details.addProperty("code", code);
        details.addProperty("levels", reason.summary());
        details.addProperty("banWave", Boolean.TRUE.equals(body.banWave()));
        audit.record(user.id(), action, null, details);
    }
}
