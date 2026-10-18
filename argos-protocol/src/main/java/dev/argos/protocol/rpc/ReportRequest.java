package dev.argos.protocol.rpc;

import com.google.gson.JsonObject;
import java.util.UUID;

/**
 * @param category one of {@link ReportCategories}
 * @param comment optional free text
 * @param evidence snapshot taken by the Agent when the report was sent: recent chat, positions, server
 */
public record ReportRequest(UUID reporter, String reporterName, String target, String category, String comment,
        JsonObject evidence) {
}
