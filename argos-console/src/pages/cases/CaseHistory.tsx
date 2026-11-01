import type { CaseEvent } from "../../api/types";
import { RESOLUTION_NAMES, STATUS_NAMES } from "../../lib/format";
import { When } from "../../ui/bits";

function describe(event: CaseEvent): string {
  const actor = event.actor?.name ?? "Argos";
  const details = event.details ?? {};
  switch (event.kind) {
    case "opened":
      if (event.actor) {
        return `${actor} opened the case`;
      }
      return details.origin === "FLAGS" ? "Argos opened the case after anticheat flags"
        : details.origin === "SECURITY_BAN" ? "Opened by a security ban"
          : details.origin === "PANOPTES" ? "Panoptes opened the case after a chat rule"
            : "Opened by a player’s report";
    case "assigned":
      return details.assignee ? `${actor} gave it to ${String(details.assignee)}` : `${actor} gave it back`;
    case "status":
      return `${actor} set it to ${STATUS_NAMES[details.status as keyof typeof STATUS_NAMES]?.toLowerCase() ?? details.status}`;
    case "verdict":
      return `${actor} closed it as ${RESOLUTION_NAMES[details.resolution as keyof typeof RESOLUTION_NAMES]?.toLowerCase() ?? details.resolution}`;
    case "reopened":
      return `${actor} reopened it to change the verdict`;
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
  return (
    <div>
      {events.length === 0 ? (
        <p className="text-ink-2">No activity yet.</p>
      ) : (
        <ol className="m-0 flex list-none flex-col gap-2 border-l border-line p-0 pl-4">
          {events.map((event) => (
            <li key={event.id} className="relative">
              <span aria-hidden className="absolute -left-[1.3rem] top-2 size-2 rounded-full bg-line-strong" />
              <p>{describe(event)}</p>
              <p className="text-[0.8125rem] text-ink-3"><When at={event.at} /></p>
            </li>
          ))}
        </ol>
      )}
    </div>
  );
}
