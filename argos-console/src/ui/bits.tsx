import { TriangleAlert } from "lucide-react";
import type { ReactNode } from "react";
import { isApiError } from "../api/client";
import type { CaseStatus, PunishmentType, Resolution } from "../api/types";
import { formatDateTime, formatRelative, PUNISHMENT_NAMES, RESOLUTION_NAMES, STATUS_NAMES } from "../lib/format";

/** A point in time, relative, with the exact date on hover and for screen readers. */
export function When({ at }: { at: string }) {
  return (
    <time dateTime={at} title={formatDateTime(at)}>
      {formatRelative(at)}
    </time>
  );
}

const PUNISHMENT_STYLES: Record<PunishmentType, string> = {
  WARN: "bg-p3-soft text-p3",
  KICK: "bg-surface-2 text-ink-2",
  MUTE: "bg-p2-soft text-p2",
  BAN: "bg-p1-soft text-p1",
  IP_BAN: "bg-p1-soft text-p1",
  SECURITY_BAN: "bg-bronze-soft text-bronze",
};

export function PunishmentTag({ type }: { type: PunishmentType }) {
  return (
    <span className={`inline-flex whitespace-nowrap rounded px-1.5 py-0.5 text-xs font-semibold ${PUNISHMENT_STYLES[type]}`}>
      {PUNISHMENT_NAMES[type]}
    </span>
  );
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
    <span title="This check is still in silent mode; its flags count for nothing yet"
      className="inline-flex whitespace-nowrap rounded bg-surface-2 px-1.5 py-0.5 text-xs font-semibold text-ink-2">
      silent
    </span>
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

/** A failed request, said plainly, with what to do. */
export function ErrorNote({ error, children }: { error?: unknown; children?: ReactNode }) {
  const message = children ?? (isApiError(error) ? error.message : "Something went wrong while loading this.");
  return (
    <div role="alert" className="flex items-start gap-2 rounded-md border border-danger/40 bg-danger-soft px-3 py-2.5 text-ink">
      <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0 text-danger" />
      <p>{message}</p>
    </div>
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

/** A heading for a part of a page, with optional actions on the right. */
export function Section({ title, actions, children, id }: {
  title: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  id?: string;
}) {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id={id}>{title}</h2>
        {actions}
      </div>
      {children}
    </section>
  );
}

/** Label and value pairs, e.g. facts about a player. */
export function Facts({ items }: { items: [ReactNode, ReactNode][] }) {
  return (
    <dl className="grid grid-cols-[max-content_1fr] gap-x-5 gap-y-1.5">
      {items.map(([label, value], index) => (
        <div key={index} className="contents">
          <dt className="text-ink-3">{label}</dt>
          <dd className="m-0 min-w-0 break-words">{value}</dd>
        </div>
      ))}
    </dl>
  );
}
