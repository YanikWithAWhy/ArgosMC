package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.evidence.EvidenceService;
import dev.argos.core.evidence.ImageSanitizer;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Screenshots and clip links at a case. Pictures go back out only as the Core wrote them, with headers that keep a
 * browser from treating them as anything but a picture.
 */
@RestController
@RequestMapping("/api/cases/{caseId}/evidence")
class EvidenceController {

    private final EvidenceService evidence;
    private final Access access;

    EvidenceController(EvidenceService evidence, Access access) {
        this.evidence = evidence;
        this.access = access;
    }

    record EvidenceView(long id, String kind, String caption, Views.PlayerRef addedBy, Instant addedAt, Integer width,
            Integer height, String url, String provider, String videoId, boolean mayDelete) {
    }

    record LinkRequest(String url, String caption) {
    }

    @GetMapping
    List<EvidenceView> list(ConsoleUser user, @PathVariable long caseId) {
        access.require(user, Permission.CASES_VIEW);
        return views(user, caseId);
    }

    @PostMapping(consumes = "multipart/form-data")
    List<EvidenceView> upload(ConsoleUser user, @PathVariable long caseId, @RequestParam("file") MultipartFile file,
            @RequestParam(value = "caption", required = false) String caption) throws IOException {
        access.require(user, Permission.EVIDENCE_ADD);
        if (file.getSize() > ImageSanitizer.MAX_BYTES) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Pictures are limited to "
                    + ImageSanitizer.MAX_BYTES / 1024 / 1024 + " MB");
        }
        byte[] bytes;
        try (InputStream input = file.getInputStream()) {
            bytes = input.readNBytes(ImageSanitizer.MAX_BYTES + 1);
        }
        evidence.addImage(user.id(), caseId, bytes, caption);
        return views(user, caseId);
    }

    @PostMapping("/link")
    List<EvidenceView> link(ConsoleUser user, @PathVariable long caseId, @RequestBody LinkRequest request) {
        access.require(user, Permission.EVIDENCE_ADD);
        evidence.addLink(user.id(), caseId, request.url(), request.caption());
        return views(user, caseId);
    }

    @GetMapping("/{id}/image")
    void image(ConsoleUser user, @PathVariable long caseId, @PathVariable long id, HttpServletResponse response)
            throws IOException {
        access.require(user, Permission.CASES_VIEW);
        EvidenceService.Image image = evidence.image(caseId, id).orElseThrow(() -> new RequestException(
                ErrorCodes.NOT_FOUND, "There is no such picture"));
        response.setContentType(image.mime());
        response.setContentLength(image.content().length);
        // Even opened on its own, the response is a picture and nothing else: no scripts, no sniffing, no framing.
        response.setHeader("Content-Security-Policy", "default-src 'none'; sandbox");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Disposition", "inline; filename=\"case-" + caseId + "-evidence-" + id
                + (image.mime().equals("image/png") ? ".png" : ".jpg") + "\"");
        response.setHeader("Cache-Control", "private, no-store");
        response.getOutputStream().write(image.content());
    }

    @DeleteMapping("/{id}")
    List<EvidenceView> delete(ConsoleUser user, @PathVariable long caseId, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        evidence.delete(user.id(), caseId, id);
        return views(user, caseId);
    }

    private List<EvidenceView> views(ConsoleUser user, long caseId) {
        return evidence.list(caseId).stream()
                .map(item -> new EvidenceView(item.id(), item.kind(), item.caption(),
                        new Views.PlayerRef(item.addedBy(), item.addedByName()), item.addedAt(), item.width(),
                        item.height(), item.url(), item.provider(), item.videoId(),
                        evidence.mayDelete(user.role(), user.id(), item)))
                .toList();
    }
}
