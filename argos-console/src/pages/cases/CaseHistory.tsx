import type { CaseEvent } from "../../api/types";
import { formatDateTime, RESOLUTION_NAMES, STATUS_NAMES } from "../../lib/format";
import { EmptyLine, Meta, When } from "../../ui/bits";

/** One step in the life of a case, as a sentence. */
function describe(event: CaseEvent): string {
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
    case "verdict":
      return `${actor} closed the case as ${RESOLUTION_NAMES[details.resolution as keyof typeof RESOLUTION_NAMES]?.toLowerCase() ?? details.resolution}`;
    case "reopened":
      return `${actor} reopened the case to change the verdict`;
    case "approval_requested":
      return `${actor} decided to ban for good; it waits for a second approval`;
    case "approved":
      return `${actor} approved the verdict of ${String(details.decidedBy ?? "the decider")}`;
    case "approval_declined":
      return `${actor} declined the verdict: ${String(details.reason ?? "")}`;
    case "approval_withdrawn":
      return details.why ? `The waiting verdict was dropped: ${String(details.why)}` : `${actor} withdrew the waiting verdict`;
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

/** What happened to the case, oldest first. */
export function CaseHistory({ events }: { events: CaseEvent[] }) {
  if (events.length === 0) {
    return <EmptyLine>Nothing has happened to this case yet.</EmptyLine>;
  }
  return (
    <ol className="m-0 flex list-none flex-col gap-3 border-l border-line p-0 pl-4">
      {events.map((event) => (
        <li key={event.id} className="relative flex flex-col gap-0.5">
          <span aria-hidden className="absolute -left-[1.3rem] top-2 size-2 rounded-full bg-line-strong" />
          <p>{describe(event)}</p>
          <Meta><When at={event.at} /></Meta>
        </li>
      ))}
    </ol>
  );
}
