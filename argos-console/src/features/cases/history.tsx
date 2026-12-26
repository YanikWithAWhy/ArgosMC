import type { ReactNode } from "react";
import type { CaseEvent, Person, Resolution } from "../../core/contract";
import { When } from "../../core/time";
import { RESOLUTION, list, names, plural, sentence, text } from "../../core/words";
import { Actor, Linked, Named } from "../../kit/marks";
import { m, settle } from "../../kit/motion";

/** One line of the case's history in words. Kinds the Console does not know yet still show with their name. */
function said({ kind, details, actor }: CaseEvent, known: (Person | null)[]): ReactNode {
  const data = details ?? {};
  const value = (key: string) => text(data[key]);
  switch (kind) {
    case "opened": return "opened the case";
    case "assigned": {
      const to = value("assignee");
      return to ? (to !== actor?.name ? <Named text={`handed the case to ${to}`} person={known.find((one) => one?.name === to) ?? null} /> : "took the case") : "gave the case back";
    }
    case "status":
      return data.expired === true ? "the time on hold is up"
        : value("waitingFor") ? <>put the case on hold: <Linked text={value("waitingFor") ?? ""} /></>
          : value("status") === "IN_PROGRESS" ? "went on with the case" : `set it to ${sentence(value("status") ?? "").toLowerCase()}`;
    case "verdict": {
      const resolution = RESOLUTION[value("resolution") as Resolution]?.label.toLowerCase() ?? value("resolution");
      return <>decided: <span className="strong">{resolution}</span>{value("justification") ? <span className="quote history-quote"><Linked text={value("justification") ?? ""} /></span> : null}</>;
    }
    case "reopened": return "opened the case again to change the verdict";
    // The other case is gone afterwards, so there is nothing to link to.
    case "merged": return value("from") ? `merged case #${value("from")} into this one` : "merged another case into this one";
    case "approval_requested": return `asked for a second approval${list(data.reasons).length ? ` for ${names(list(data.reasons))}` : ""}`;
    case "approved": return "approved the verdict";
    case "approval_declined": return <>declined the verdict{value("reason") ? <span className="quote history-quote"><Linked text={value("reason") ?? ""} /></span> : null}</>;
    case "approval_withdrawn": return "took the verdict back before it was approved";
    case "wave_queued": return `decided it for the next ban wave${list(data.reasons).length ? `: ${names(list(data.reasons))}` : ""}`;
    case "wave_issued": return data.early === true ? "punished before the ban wave" : "punished with the ban wave";
    case "wave_withdrawn": return "took the verdict out of the ban wave";
    case "wave_dropped": return "dropped the verdict from the ban wave";
    case "evidence_added": return `added evidence${value("caption") ? `: ${value("caption")}` : ""}`;
    case "evidence_removed": return `removed evidence${value("caption") ? `: ${value("caption")}` : ""}`;
    default: return sentence(kind).toLowerCase();
  }
}

export function History({ events, assignee }: { events: CaseEvent[]; assignee: Person | null }) {
  // The history keeps only the name of whoever got the case. Most of them did something here, too.
  const known = [assignee, ...events.map(({ actor }) => actor)];
  return (
    <ol className="history" aria-label={plural(events.length, "entry", "entries")}>
      {events.map((event) => (
        <m.li key={event.id} layout="position" initial={{ opacity: 0, x: -6 }} animate={{ opacity: 1, x: 0 }} transition={settle}>
          <span className="history-dot" aria-hidden />
          <span className="muted small"><When at={event.at} /></span>
          <div className="break"><Actor person={event.actor} /> {said(event, known)}</div>
        </m.li>
      ))}
    </ol>
  );
}
