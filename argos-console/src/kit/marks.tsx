import {
  AlarmClock, Ban, CircleCheck, CircleDashed, CircleDot, CircleHelp, CirclePause, Gavel, Hourglass, LogOut, MicOff, Network,
  ShieldAlert, ShieldCheck, TriangleAlert, Waves, type LucideIcon,
} from "lucide-react";
import type { ReactNode } from "react";
import { Link } from "react-router";
import type { CaseRow, Person, Priority, PunishmentRow, PunishmentType } from "../core/contract";
import { useSession } from "../core/session";
import { Left, moment } from "../core/time";
import { PRIORITY, caseState, punishmentName } from "../core/words";
import { mayOpen, placeOf } from "../shell/places";
import { Tag } from "./data";

/** Priority as bars, like the ping in the player list, so it can be told apart without its colour. */
export function PriorityMark({ priority, bare }: { priority: Priority; bare?: boolean }) {
  const { label, tone, bars } = PRIORITY[priority];
  return (
    <span className={`priority tone-${tone}`} title={bare ? `${label} priority` : undefined}>
      <svg width="15" height="14" viewBox="0 0 15 14" aria-hidden>
        {[0, 1, 2, 3].map((bar) => (
          <rect key={bar} x={bar * 4} y={10 - bar * 3} width="3" height={4 + bar * 3} rx="0.75" fill="currentColor" opacity={bar < bars ? 1 : 0.24} />
        ))}
      </svg>
      <span className={bare ? "sr-only" : undefined}>{label}</span>
    </span>
  );
}

function stateIcon(row: CaseRow): [LucideIcon, string] {
  if (row.status === "CLOSED") {
    return row.resolution === "JUSTIFIED" ? [Gavel, "plain"] : row.resolution === "UNJUSTIFIED" ? [ShieldCheck, "plain"] : [CircleHelp, "plain"];
  }
  if (row.awaitingApproval) {
    return [Hourglass, "high"];
  }
  if (row.awaitingWave) {
    return [Waves, "medium"];
  }
  return row.status === "NEW" ? [CircleDashed, "plain"] : row.status === "WAITING" ? [CirclePause, "plain"] : [CircleDot, "good"];
}

export function CaseState({ row }: { row: CaseRow }) {
  const [Icon, tone] = stateIcon(row);
  return <span className="mark"><Icon size={15} className={`tone-${tone}`} aria-hidden />{caseState(row)}</span>;
}

const PUNISHMENT_ICONS: Record<PunishmentType, LucideIcon> = {
  WARN: TriangleAlert,
  KICK: LogOut,
  MUTE: MicOff,
  BAN: Ban,
  IP_BAN: Network,
  SECURITY_BAN: ShieldAlert,
};

export function PunishmentName({ type }: { type: string }) {
  const Icon = PUNISHMENT_ICONS[type as PunishmentType] ?? Gavel;
  return <span className="mark"><Icon size={15} className="muted" aria-hidden />{punishmentName(type)}</span>;
}

/** Where a punishment stands now: revoked, over, permanent or how long it still runs. */
export function PunishmentState({ punishment }: { punishment: PunishmentRow }) {
  if (punishment.revokedAt) {
    return <span className="mark"><CircleCheck size={15} className="tone-good" aria-hidden />Revoked</span>;
  }
  if (!punishment.active) {
    return <span className="muted">{punishment.endsAt && punishment.endsAt !== punishment.startsAt ? `Ended ${moment(punishment.endsAt)}` : "Done"}</span>;
  }
  return (
    <span className="mark">
      <AlarmClock size={15} className="tone-high" aria-hidden />
      {punishment.endsAt ? <Left until={punishment.endsAt} /> : "Permanent"}
    </span>
  );
}

/** Words that lead to another page. For someone who may not open it, they stay just words. */
export function Go({ to, children, ...rest }: { to: string; className?: string; translate?: "no"; children: ReactNode }) {
  const { may } = useSession();
  const place = placeOf(to.replace(/\?.*$/, ""));
  return place && !mayOpen(place, may) ? <span {...rest}>{children}</span> : <Link to={to} {...rest}>{children}</Link>;
}

export function PlayerLink({ person }: { person: Person }) {
  return <Go to={`/players/${person.id}`} className="name" translate="no">{person.name}</Go>;
}

/** Who did it, where a sentence starts with them: a staff member, or Argos itself. */
export const Actor = ({ person }: { person: Person | null }) => person ? <PlayerLink person={person} /> : <span className="name">Argos</span>;

/** The same in the middle of a text or in a table, where the name is not the main thing. */
export const Who = ({ person }: { person: Person | null }) =>
  person ? <Go to={`/players/${person.id}`} className="who" translate="no">{person.name}</Go> : "Argos";

/** Words of the Core with someone's name in them, which leads to that person. */
export function Named({ text, person }: { text: string; person: Person | null }) {
  const at = person ? text.lastIndexOf(person.name) : -1;
  return person && at >= 0 ? <>{text.slice(0, at)}<Who person={person} />{text.slice(at + person.name.length)}</> : text;
}

/** A text as it was written. Where it mentions a case, that leads there; @param here the case it is shown in */
export function Linked({ text, here }: { text: string; here?: number }) {
  return text.split(/(\bcase #\d+)/i).map((part, index) => {
    const id = index % 2 ? part.replace(/\D/g, "") : null;
    return id && id !== String(here) ? <Go key={index} to={`/cases/${id}`}>{part}</Go> : part;
  });
}

export function Online({ online, label }: { online: boolean; label?: boolean }) {
  return online ? (
    <span className="online"><span className="online-dot" aria-hidden /><span className={label ? undefined : "sr-only"}>Online</span></span>
  ) : label ? <span className="muted">Offline</span> : null;
}

const LOADERS = new Set(["fabric", "forge", "neoforge", "quilt"]);

/** Whether someone plays with mods. The client says so itself, so "vanilla" does not prove that there are none. */
export function Mods({ brand }: { brand: string | null | undefined }) {
  const name = brand?.toLowerCase();
  return name && LOADERS.has(name) ? <Tag tone="medium">With mods</Tag> : name === "vanilla" ? <span className="muted">says it has no mods</span> : null;
}
