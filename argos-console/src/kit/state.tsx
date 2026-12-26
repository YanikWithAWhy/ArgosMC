import type { UseQueryResult } from "@tanstack/react-query";
import { CircleAlert, Info, RotateCw, TriangleAlert, type LucideIcon } from "lucide-react";
import type { ReactNode } from "react";
import { explain } from "../core/http";
import { Button } from "./button";
import { m, move } from "./motion";

/** Grey lines where the content will be. They wait a moment before they show, so quick answers do not flicker. */
export function Waiting({ lines = 5, label = "Loading" }: { lines?: number; label?: string }) {
  return (
    <div className="waiting" role="status" aria-busy="true">
      <span className="sr-only">{label}</span>
      {Array.from({ length: lines }, (_, index) => <span key={index} className="waiting-line" aria-hidden />)}
    </div>
  );
}

export function Failure({ error, retry, compact }: { error: unknown; retry?: () => void; compact?: boolean }) {
  return (
    <div className={`note note-critical${compact ? "" : " note-roomy"}`} role="alert">
      <CircleAlert size={18} aria-hidden />
      <div className="stack gap-2 grow">
        <p>{explain(error)}</p>
        {retry ? <div><Button small icon={RotateCw} onClick={retry}>Try again</Button></div> : null}
      </div>
    </div>
  );
}

/** Nothing there yet: says why and, if there is something to do about it, what. */
export function Empty({ title, children, action }: { title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className="empty">
      <p className="strong">{title}</p>
      {children ? <p className="muted">{children}</p> : null}
      {action}
    </div>
  );
}

type NoteTone = "info" | "high" | "critical" | "good";
const NOTE_ICONS: Record<NoteTone, LucideIcon> = { info: Info, high: TriangleAlert, critical: CircleAlert, good: Info };

export function Note({ tone = "info", icon, children, action }: {
  tone?: NoteTone;
  icon?: LucideIcon;
  children: ReactNode;
  action?: ReactNode;
}) {
  const Icon = icon ?? NOTE_ICONS[tone];
  return (
    <div className={`note note-${tone}`}>
      <Icon size={18} aria-hidden />
      <div className="grow">{children}</div>
      {action}
    </div>
  );
}

/** The three states of anything that is loaded: waiting, failed, there. An older answer stays while a new one comes. */
export function Loaded<T>({ query, lines, children, compact }: {
  query: UseQueryResult<T>;
  lines?: number;
  children: (data: T) => ReactNode;
  compact?: boolean;
}) {
  if (query.data !== undefined) {
    return (
      <m.div className="loaded" initial={{ opacity: 0 }} animate={{ opacity: 1 }} transition={move}
        data-stale={query.isPlaceholderData || undefined}>
        {children(query.data)}
      </m.div>
    );
  }
  return query.isError
    ? <Failure error={query.error} retry={() => void query.refetch()} compact={compact} />
    : <Waiting lines={lines} />;
}
