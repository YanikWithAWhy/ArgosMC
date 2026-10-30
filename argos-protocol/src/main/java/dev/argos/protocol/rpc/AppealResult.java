package dev.argos.protocol.rpc;

/**
 * @param punishmentId the mute the appeal is about
 * @param status {@code OPEN}, {@code ACCEPTED} or {@code REJECTED}
 * @param reply what the staff answered, or {@code null}
 * @param created whether the appeal was made just now
 */
public record AppealResult(long punishmentId, String status, String reply, boolean created) {
}
