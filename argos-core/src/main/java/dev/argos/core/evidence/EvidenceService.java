package dev.argos.core.evidence;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.CaseEvents;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseRepository.StoredCase;
import dev.argos.core.connections.RequestException;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Screenshots and clip links at a case. Staff who work on cases add them while the case is open; whoever added one,
 * or someone allowed to hand cases over, removes it. See {@link ImageSanitizer} and {@link ClipLink} for what
 * becomes of an upload or a link.
 */
@Service
public class EvidenceService {

    public static final int MAX_PER_CASE = 30;
    private static final int MAX_CAPTION = 200;

    /** One piece of evidence, without the picture itself. */
    public record Item(long id, String kind, String caption, UUID addedBy, String addedByName, Instant addedAt,
            String mime, Integer width, Integer height, String url, String provider, String videoId) {
    }

    public record Image(byte[] content, String mime) {
    }

    private final JdbcClient jdbc;
    private final CaseRepository cases;
    private final CaseEvents events;
    private final StaffDirectory staff;
    private final AuditLog audit;

    EvidenceService(JdbcClient jdbc, CaseRepository cases, CaseEvents events, StaffDirectory staff, AuditLog audit) {
        this.jdbc = jdbc;
        this.cases = cases;
        this.events = events;
        this.staff = staff;
        this.audit = audit;
    }

    public List<Item> list(long caseId) {
        return jdbc.sql("""
                SELECT e.id, e.kind, e.caption, e.added_by, p.name, e.added_at, e.mime, e.width, e.height, e.url,
                       e.provider, e.video_id
                FROM case_evidence e LEFT JOIN players p ON p.uuid = e.added_by
                WHERE e.case_id = ? ORDER BY e.added_at, e.id
                """)
                .param(caseId)
                .query((rs, row) -> new Item(rs.getLong("id"), rs.getString("kind"), rs.getString("caption"),
                        rs.getObject("added_by", UUID.class), rs.getString("name"), Sql.instant(rs, "added_at"),
                        rs.getString("mime"), rs.getObject("width", Integer.class), rs.getObject("height", Integer.class),
                        rs.getString("url"), rs.getString("provider"), rs.getString("video_id")))
                .list();
    }

    public Optional<Image> image(long caseId, long id) {
        return jdbc.sql("SELECT content, mime FROM case_evidence WHERE id = ? AND case_id = ? AND kind = 'IMAGE'")
                .params(id, caseId)
                .query((rs, row) -> new Image(rs.getBytes("content"), rs.getString("mime")))
                .optional();
    }

    @Transactional
    public long addImage(UUID actor, long caseId, byte[] upload, String caption) {
        StoredCase stored = openCase(actor, caseId);
        ImageSanitizer.Sanitized image;
        try {
            image = ImageSanitizer.sanitize(upload);
        } catch (ImageSanitizer.Refused e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, e.getMessage());
        }
        long id = jdbc.sql("""
                INSERT INTO case_evidence (case_id, kind, caption, added_by, content, mime, width, height)
                VALUES (?, 'IMAGE', ?, ?, ?, ?, ?, ?) RETURNING id
                """)
                .params(caseId, caption(caption), actor, image.content(), image.mime(), image.width(), image.height())
                .query(Long.class)
                .single();
        added(actor, stored, id, "IMAGE", null);
        return id;
    }

    @Transactional
    public long addLink(UUID actor, long caseId, String url, String caption) {
        StoredCase stored = openCase(actor, caseId);
        ClipLink link = ClipLink.parse(url).orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                "Link a clip on YouTube, Streamable, Twitch or Medal"));
        long id = jdbc.sql("""
                INSERT INTO case_evidence (case_id, kind, caption, added_by, url, provider, video_id)
                VALUES (?, 'LINK', ?, ?, ?, ?, ?) RETURNING id
                """)
                .params(caseId, caption(caption), actor, link.url(), link.provider(), link.videoId())
                .query(Long.class)
                .single();
        added(actor, stored, id, "LINK", link.provider());
        return id;
    }

    @Transactional
    public void delete(UUID actor, long caseId, long id) {
        Role role = staff.requireStaff(actor);
        StoredCase stored = cases.find(caseId).orElseThrow(() -> notFound(caseId));
        UUID addedBy = jdbc.sql("SELECT added_by FROM case_evidence WHERE id = ? AND case_id = ?")
                .params(id, caseId)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such evidence"));
        if (actor.equals(addedBy) ? !role.has(Permission.EVIDENCE_ADD) : !role.has(Permission.EVIDENCE_REMOVE_ANY)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Only whoever added it, or staff allowed to remove "
                    + "others' evidence, can remove it");
        }
        jdbc.sql("DELETE FROM case_evidence WHERE id = ?").param(id).update();
        JsonObject details = new JsonObject();
        details.addProperty("evidence", id);
        events.add(caseId, actor, "evidence_removed", details);
        details.addProperty("case", caseId);
        audit.record(actor, "evidence_removed", stored.target(), details);
    }

    /** Whether the actor may remove this piece: they added it and may add evidence, or they may remove others'. */
    public boolean mayDelete(Role role, UUID actor, Item item) {
        return actor.equals(item.addedBy()) ? role.has(Permission.EVIDENCE_ADD) : role.has(Permission.EVIDENCE_REMOVE_ANY);
    }

    private StoredCase openCase(UUID actor, long caseId) {
        staff.require(actor, Permission.EVIDENCE_ADD);
        StoredCase stored = cases.find(caseId).orElseThrow(() -> notFound(caseId));
        if (!stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is closed");
        }
        int count = jdbc.sql("SELECT count(*) FROM case_evidence WHERE case_id = ?").param(caseId)
                .query(Integer.class).single();
        if (count >= MAX_PER_CASE) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "A case holds at most " + MAX_PER_CASE
                    + " pictures and links");
        }
        return stored;
    }

    private void added(UUID actor, StoredCase stored, long id, String kind, String provider) {
        JsonObject details = new JsonObject();
        details.addProperty("evidence", id);
        details.addProperty("kind", kind);
        if (provider != null) {
            details.addProperty("provider", provider);
        }
        events.add(stored.id(), actor, "evidence_added", details);
        details.addProperty("case", stored.id());
        audit.record(actor, "evidence_added", stored.target(), details);
    }

    private static String caption(String caption) {
        if (caption == null || caption.isBlank()) {
            return null;
        }
        String clean = caption.strip();
        if (clean.length() > MAX_CAPTION) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep the caption under " + MAX_CAPTION + " characters");
        }
        return clean;
    }

    private static RequestException notFound(long caseId) {
        return new RequestException(ErrorCodes.NOT_FOUND, "There is no case #" + caseId);
    }
}
