import type { CaseEvent } from "../../api/types";
import { formatDateTime, RESOLUTION_NAMES, STATUS_NAMES } from "../../lib/format";

/** One step in the life of a case, as a sentence. */
export function describe(event: CaseEvent): string {
  const actor = event.actor?.name ?? "Argos";
  const details = event.details ?? {};
  switch (event.kind) {
    case "opened":
      if (event.actor) {
        return `${actor} opened the case`;
      }
      return details.origin === "FLAGS" ? "Argos opened the case because the anticheat flagged the player"
        : details.origin === "SECURITY_BAN" ? "Argos opened the case when it locked the account with a security ban"
          : details.origin === "PANOPTES" ? "The chat filter (Panoptes) opened the case after a message broke a rule"
            : "Argos opened the case after a player’s report";
    case "assigned":
      return !details.assignee ? `${actor} gave the case back`
        : details.assignee === event.actor?.name ? `${actor} took the case`
          : `${actor} gave the case to ${String(details.assignee)}`;
    case "status":
      if (details.status === "WAITING") {
        const until = typeof details.until === "string" ? ` until ${formatDateTime(details.until)}` : "";
        return details.waitingFor
          ? `${actor} put the case on hold${until}, waiting for: ${String(details.waitingFor)}`
          : `${actor} put the case on hold${until}`;
      }
      if (details.status === "IN_PROGRESS") {
        return event.actor ? `${actor} took the case off hold` : "The waiting time ran out; the case is back in progress";
      }
      return `${actor} set the case to ${STATUS_NAMES[details.status as keyof typeof STATUS_NAMES]?.toLowerCase() ?? details.status}`;
    case "verdict": {
      const closed = `${actor} closed the case as ${RESOLUTION_NAMES[details.resolution as keyof typeof RESOLUTION_NAMES]?.toLowerCase() ?? details.resolution}`;
      const told = Number(details.reportersTold ?? 0);
      return told > 0 ? `${closed} and told ${told === 1 ? "the reporter" : `${told} reporters`}` : closed;
    }
    case "reopened":
      return `${actor} reopened the case to change the verdict`;
    case "approval_requested":
      return `${actor} decided to ban permanently; it waits for a second approval`;
    case "approved":
      return `${actor} approved the verdict of ${String(details.decidedBy ?? "the decider")}`;
    case "approval_declined":
      return `${actor} declined the verdict: ${String(details.reason ?? "")}`;
    case "approval_withdrawn":
      return details.why ? `The waiting verdict was dropped: ${String(details.why)}` : `${actor} withdrew the waiting verdict`;
    case "wave_queued":
      return `${actor} decided; the verdict waits for the next ban wave`;
    case "wave_issued":
      return details.early ? `${actor} punished immediately instead of waiting for the ban wave`
        : "The ban wave carried out the verdict";
    case "wave_withdrawn":
      return details.why ? `The verdict waiting for the ban wave was dropped: ${String(details.why)}`
        : `${actor} withdrew the verdict waiting for the ban wave`;
    case "wave_dropped":
      return `${actor} dropped the verdict of ${String(details.decidedBy ?? "the decider")} from the ban wave`;
    case "evidence_added":
      return details.kind === "LINK" ? `${actor} added a clip` : `${actor} added a screenshot`;
    case "evidence_removed":
      return `${actor} removed a screenshot or clip`;
    case "merged":
      return `Case #${String(details.from)} was merged into this one`;
    default:
      return `${actor}: ${event.kind}`;
  }
}
