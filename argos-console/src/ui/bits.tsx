import { TriangleAlert } from "lucide-react";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { isApiError } from "../api/client";
import type { CaseStatus, PunishmentType, Resolution } from "../api/types";
import { formatDateTime, formatRelative, PUNISHMENT_NAMES, RESOLUTION_NAMES, STATUS_NAMES } from "../lib/format";
import { Chip, type Tone } from "./Chip";

/*
 * The small parts pages are built from. A page is made of sections; a section has a heading, maybe a count, a
 * sentence on what it shows and actions on the right. Inside, like things (reports, notes, punishments) are items
 * of an ItemList: the main line, the text, a Meta line with who, when and where, and ItemActions. Recorded data
 * sits in a Well, a state worth knowing about in a Notice. Text has three sizes: body, meta (who, when, small
 * actions) and chips.
 */

/** A point in time, relative, with the exact date on hover and for screen readers. */
export function When({ at }: { at: string }) {
  return (
    <time dateTime={at} title={formatDateTime(at)}>
      {formatRelative(at)}
    </time>
  );
}

const PUNISHMENT_TONES: Record<PunishmentType, Tone> = {
  WARN: "p3",
  KICK: "neutral",
  MUTE: "p2",
  BAN: "p1",
  IP_BAN: "p1",
  SECURITY_BAN: "bronze",
};

export function PunishmentTag({ type }: { type: PunishmentType }) {
  return <Chip tone={PUNISHMENT_TONES[type]}>{PUNISHMENT_NAMES[type]}</Chip>;
}

export function StatusTag({ status, resolution }: { status: CaseStatus; resolution?: Resolution | null }) {
  if (status === "CLOSED" && resolution) {
    const style = resolution === "JUSTIFIED" ? "text-p1" : resolution === "UNJUSTIFIED" ? "text-good" : "text-ink-2";
    return <span className={`text-[0.8125rem] font-medium ${style}`}>{RESOLUTION_NAMES[resolution]}</span>;
  }
  const style = status === "NEW" ? "text-teal" : status === "WAITING" ? "text-p3" : "text-ink-2";
  return <span className={`text-[0.8125rem] font-medium ${style}`}>{STATUS_NAMES[status]}</span>;
}

/** Marks flags of an own check that is still in silent mode. */
export function SilentTag() {
  return (
    <Chip title="This check is still on trial (silent mode): its flags are shown, but do not count yet.">silent</Chip>
  );
}

export function OnlineDot({ online }: { online: boolean }) {
  return online ? (
    <span className="inline-flex items-center gap-1 text-xs font-medium text-good">
      <span aria-hidden className="size-1.5 rounded-full bg-good" />
      online
    </span>
  ) : null;
}

const NOTICE_TONES = {
  neutral: "border-line bg-surface-2",
  hold: "border-p3/40 bg-p3-soft",
  danger: "border-danger/40 bg-danger-soft",
  /** Argos' own measures that wait for staff: a locked account, a ban waiting for a second approval */
  bronze: "border-bronze/50 bg-bronze-soft",
} as const;

/** A state worth knowing about before going on: a case on hold, a verdict that can still change. */
export function Notice({ tone = "neutral", icon, role, children }: {
  tone?: keyof typeof NOTICE_TONES;
  icon?: ReactNode;
  role?: "alert" | "status";
  children: ReactNode;
}) {
  return (
    <div role={role} className={`flex items-start gap-2 rounded-md border px-3 py-2.5 text-ink ${NOTICE_TONES[tone]}`}>
      {icon ? <span className="mt-0.5 shrink-0 [&>svg]:size-4">{icon}</span> : null}
      <div className="flex min-w-0 flex-1 flex-col items-start gap-2">{children}</div>
    </div>
  );
}

/** A failed request, said plainly, with what to do. */
export function ErrorNote({ error, children }: { error?: unknown; children?: ReactNode }) {
  const message = children ?? (isApiError(error) ? error.message : "Something went wrong while loading this.");
  return (
    <Notice tone="danger" role="alert" icon={<TriangleAlert aria-hidden className="text-danger" />}>
      <p>{message}</p>
    </Notice>
  );
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="flex flex-col items-start gap-1 px-1 py-8">
      <p className="font-medium">{title}</p>
      {children ? <p className="text-ink-2">{children}</p> : null}
    </div>
  );
}

/** A section with nothing in it yet, in one plain line. */
export function EmptyLine({ children }: { children: ReactNode }) {
  return <p className="text-ink-2">{children}</p>;
}

export function Loading({ label = "Loading…" }: { label?: string }) {
  return (
    <div aria-busy="true" aria-live="polite" className="flex flex-col gap-2 py-4">
      <span className="sr-only">{label}</span>
      <div className="h-4 w-2/3 animate-pulse rounded bg-surface-2" />
      <div className="h-4 w-1/2 animate-pulse rounded bg-surface-2" />
      <div className="h-4 w-3/5 animate-pulse rounded bg-surface-2" />
    </div>
  );
}

/** How many there are, next to a heading or tab. Nothing for 0 or null. */
export function Count({ value, active = false }: { value: number | null | undefined; active?: boolean }) {
  return value ? (
    <span className={`rounded-full px-1.5 text-xs font-semibold ${active ? "bg-teal-soft text-teal" : "bg-surface-2 text-ink-2"}`}>
      {value}
    </span>
  ) : null;
}

/** A heading for a part of a page, with an optional count, a sentence on what it shows, and actions on the right. */
export function Section({ title, count, description, actions, children, id }: {
  title: ReactNode;
  count?: number | null;
  description?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  id?: string;
}) {
  return (
    <section aria-labelledby={id} className="flex min-w-0 flex-col gap-3">
      <div className="flex flex-col gap-1">
        <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
          <div className="flex items-center gap-2">
            <h2 id={id}>{title}</h2>
            <Count value={count} />
          </div>
          {actions}
        </div>
        {description ? <p className="text-ink-2">{description}</p> : null}
      </div>
      {children}
    </section>
  );
}

/** Label and value pairs, e.g. facts about a player. */
export function Facts({ items }: { items: [ReactNode, ReactNode][] }) {
  return (
    <dl className="m-0 grid grid-cols-[max-content_1fr] gap-x-5 gap-y-1.5">
      {items.map(([label, value], index) => (
        <div key={index} className="contents">
          <dt className="text-ink-3">{label}</dt>
          <dd className="m-0 min-w-0 break-words">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

/** Like things one below the other, a line between them: reports, notes, punishments. */
export function ItemList({ label, children }: { label?: string; children: ReactNode }) {
  return <ul aria-label={label} className="m-0 flex list-none flex-col divide-y divide-line p-0">{children}</ul>;
}

/** One entry of an ItemList. Muted for things that no longer apply, like a revoked punishment. */
export function Item({ muted = false, children }: { muted?: boolean; children: ReactNode }) {
  return (
    <li className={`flex min-w-0 flex-col gap-1 py-3 first:pt-0 last:pb-0 ${muted ? "opacity-70" : ""}`}>{children}</li>
  );
}

/** Who, when and where: the small line under an item or a control. */
export function Meta({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <p className={`text-[0.8125rem] text-ink-3 ${className}`}>{children}</p>;
}

/** The look of a small text action; also for links, e.g. to the player file. */
export const TEXT_ACTION = "link inline-flex items-center gap-1 text-[0.8125rem] font-medium";

/** A small action in text form, for things done to one item rather than the whole page. */
export function TextButton({ className = "", children, ...rest }: ButtonHTMLAttributes<HTMLButtonElement>) {
  return <button type="button" className={`${TEXT_ACTION} ${className}`} {...rest}>{children}</button>;
}

/** The row of text actions under an item. */
export function ItemActions({ children }: { children: ReactNode }) {
  return <div className="flex flex-wrap items-center gap-x-4 gap-y-1 pt-0.5">{children}</div>;
}

/** Recorded data, set apart from the text around it: what the server logged, what a verdict will issue. */
export function Well({ title, children }: { title?: ReactNode; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-2 rounded-md bg-surface-2 p-3">
      {title ? <p className="text-[0.8125rem] font-medium text-ink-2">{title}</p> : null}
      {children}
    </div>
  );
}
