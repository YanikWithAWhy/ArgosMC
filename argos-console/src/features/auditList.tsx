import { ChevronRight } from "lucide-react";
import { useState } from "react";
import type { AuditEntry, Person } from "../core/contract";
import { caseOf, gist, phraseOf } from "../core/auditWords";
import { useCore } from "../core/query";
import { useSession } from "../core/session";
import { clockTime, dayName, exactTime } from "../core/time";
import { sentence, shown } from "../core/words";
import { Copy } from "../kit/button";
import { Fact, Facts } from "../kit/data";
import { Actor, Go, Linked, PlayerLink, Who } from "../kit/marks";
import { Reveal } from "../kit/motion";
import { punishmentPage } from "../shell/places";

const CASES = new Set(["case", "cases", "failedCases"]);
const PUNISHMENTS = new Set(["punishment", "punishments", "lifted", "revoked", "restored"]);
const STAFF = new Set(["assignee", "decidedBy"]);

/** The page that the numbers in a detail belong to. */
function pageOf(detail: string, action: string): ((id: string) => string) | null {
  if (CASES.has(detail)) {
    return (id) => `/cases/${id}`;
  }
  if (PUNISHMENTS.has(detail)) {
    return punishmentPage;
  }
  if (detail === "appeal") {
    return (id) => `/appeals?appeal=${id}`;
  }
  // A rule that was deleted has no page any more.
  return detail === "id" && action.startsWith("panoptes_rule_") && action !== "panoptes_rule_deleted" ? (id) => `/manage/panoptes/rules/${id}` : null;
}

/** What was recorded, as it is. Numbers of cases and the like, and names of staff, lead to their page. */
function Recorded({ detail, value, action, staff }: { detail: string; value: unknown; action: string; staff: Person[] | undefined }) {
  const words = shown(value);
  const page = pageOf(detail, action);
  if (page) {
    // "3", "12, 13" or "[#12 BAN, #13 MUTE]"
    return words.split(/(#?\d+(?: [A-Z_]+)?)/).map((part, index) => index % 2 ? <Go key={index} to={page(part.replace(/\D/g, ""))}>{part}</Go> : part);
  }
  const person = STAFF.has(detail) ? staff?.find(({ name }) => name === words) : undefined;
  return person ? <Who person={person} /> : <Linked text={words} />;
}

/**
 * Entries of the audit log as sentences, by day. Each opens to everything that was recorded with it.
 * @param about whom all of them are about, on that player's own page
 */
export function AuditList({ entries, about }: { entries: AuditEntry[]; about?: Person }) {
  const { may } = useSession();
  const staff = useCore<Person[]>("/audit/actors", { fresh: 300, enabled: may("audit.view") });
  const [open, setOpen] = useState<ReadonlySet<number>>(new Set());
  const flip = (id: number) => setOpen((before) => {
    const next = new Set(before);
    if (!next.delete(id)) {
      next.add(id);
    }
    return next;
  });
  let day = "";
  return (
    <ol>
      {entries.map((entry) => {
        // Staff who do something to their own account are the target too, and need no second mention.
        const subject = entry.target ?? about ?? null;
        const target = subject?.id === entry.actor?.id ? null : subject;
        const [before, after] = phraseOf({ action: entry.action, target });
        const today = dayName(entry.at);
        const fresh = today !== day;
        day = today;
        const caseId = caseOf(entry);
        const opened = open.has(entry.id);
        return (
          <li key={entry.id}>
            {fresh ? <h3 className="events-day">{today}</h3> : null}
            <div className="log-line">
              <button type="button" className="log-open" aria-expanded={opened} aria-label="All details" onClick={() => flip(entry.id)}>
                <ChevronRight size={15} aria-hidden />
              </button>
              <time dateTime={entry.at} title={exactTime(entry.at)} className="event-time">{clockTime(entry.at)}</time>
              <span className="break">
                <Actor person={entry.actor} /> {before}{target ? target.id === about?.id ? <span className="name" translate="no">{target.name}</span> : <PlayerLink person={target} /> : null}{after}
                {caseId ? <> <Go to={`/cases/${caseId}`} className="muted">Case #{caseId}</Go></> : null}
              </span>
              <span className="muted cut log-gist">{gist(entry)}</span>
            </div>
            <Reveal show={opened}>
              <div className="log-details">
                <Facts>
                  <Fact label="Time">{exactTime(entry.at)}</Fact>
                  <Fact label="Action"><code>{entry.action}</code></Fact>
                  {entry.target ? <Fact label="About"><Who person={entry.target} /> <code className="muted">{entry.target.id}</code><Copy text={entry.target.id} label="Copy UUID" /></Fact> : null}
                  {Object.entries(entry.details ?? {}).map(([key, value]) => (
                    <Fact key={key} label={sentence(key)}><Recorded detail={key} value={value} action={entry.action} staff={staff.data} /></Fact>
                  ))}
                </Facts>
              </div>
            </Reveal>
          </li>
        );
      })}
    </ol>
  );
}
