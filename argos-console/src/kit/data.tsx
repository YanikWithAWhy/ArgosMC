import { ChevronLeft, ChevronRight } from "lucide-react";
import type { ComponentProps, ReactNode } from "react";
import { IconButton } from "./button";
import { m, settle } from "./motion";

/** The frame of every page: what it is, what can be done here, then the content. */
export function Page({ title, tab, about, actions, children, narrow }: {
  title: ReactNode;
  /** What the browser tab says. */
  tab: string;
  about?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  narrow?: boolean;
}) {
  return (
    <div className={`page${narrow ? " page-narrow" : ""}`}>
      <title>{`${tab} - Argos`}</title>
      <header className="page-top">
        <div className="stack gap-1">
          <h1 className="page-title">{title}</h1>
          {about ? <div className="soft">{about}</div> : null}
        </div>
        {actions ? <div className="line page-actions">{actions}</div> : null}
      </header>
      {children}
    </div>
  );
}

export function Panel({ title, actions, children, flush, className = "" }: {
  title?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  /** For tables and lists that reach the edge themselves. */
  flush?: boolean;
  className?: string;
}) {
  return (
    <section className={`panel${flush ? " panel-flush" : ""} ${className}`}>
      {title || actions ? (
        <header className="panel-head">
          <h2 className="panel-name">{title}</h2>
          {actions ? <div className="line end">{actions}</div> : null}
        </header>
      ) : null}
      {children}
    </section>
  );
}

/** Scrolls sideways inside itself when the columns do not fit, never the whole page. */
export function Table({ label, head, children, className = "" }: {
  label: string;
  head: { key: string; label: ReactNode; className?: string; hidden?: boolean }[];
  children: ReactNode;
  className?: string;
}) {
  return (
    <div className="table-scroll" tabIndex={0} role="region" aria-label={label}>
      <table className={`table ${className}`}>
        <thead>
          <tr>
            {head.map((column) => (
              <th key={column.key} scope="col" className={column.className}>
                {column.hidden ? <span className="sr-only">{column.label}</span> : column.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}

/** A row that slides to its new place when the order changes. */
export function Row({ children, ...rest }: ComponentProps<typeof m.tr>) {
  return (
    <m.tr layout="position" initial={{ opacity: 0 }} animate={{ opacity: 1 }} transition={settle} {...rest}>
      {children}
    </m.tr>
  );
}

/** Name and value pairs. */
export function Facts({ children }: { children: ReactNode }) {
  return <dl className="facts">{children}</dl>;
}

export function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="fact">
      <dt>{label}</dt>
      <dd>{children}</dd>
    </div>
  );
}

export function Pager({ page, pageSize, total, onPage, what }: {
  page: number;
  pageSize: number;
  total: number;
  onPage: (page: number) => void;
  what: string;
}) {
  const last = Math.max(0, Math.ceil(total / pageSize) - 1);
  return (
    <nav className="pager" aria-label="Pages">
      <span className="small muted" role="status">
        {total === 0 ? `No ${what}` : `${page * pageSize + 1} to ${Math.min(total, (page + 1) * pageSize)} of ${total} ${what}`}
      </span>
      {last > 0 ? (
        <span className="row gap-1 end">
          <IconButton label="Previous page" icon={ChevronLeft} disabled={page === 0} onClick={() => onPage(page - 1)} />
          <IconButton label="Next page" icon={ChevronRight} disabled={page >= last} onClick={() => onPage(page + 1)} />
        </span>
      ) : null}
    </nav>
  );
}

export function Tag({ children, tone = "plain" }: {
  children: ReactNode;
  tone?: "plain" | "critical" | "high" | "medium" | "good";
}) {
  return <span className={`tag tag-${tone}`}>{children}</span>;
}
