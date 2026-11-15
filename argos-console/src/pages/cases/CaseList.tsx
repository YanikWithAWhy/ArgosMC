import { Search } from "lucide-react";
import { Link, useParams } from "react-router";
import { useCaseList, type QueueView } from "../../api/queries";
import type { CaseRow, Priority } from "../../api/types";
import { PRIORITY_NAMES } from "../../lib/format";
import { Empty, ErrorNote, Loading, OnlineDot, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { PriorityEye } from "../../ui/PriorityEye";
import { CaseChips } from "./CaseChips";

export interface CaseFilter {
  view: QueueView;
  q: string;
  priority: Priority | "";
  page: number;
}

export const DEFAULT_FILTER: CaseFilter = { view: "open", q: "", priority: "", page: 0 };

const VIEWS: { value: QueueView; label: string }[] = [
  { value: "open", label: "Open" },
  { value: "mine", label: "Mine" },
  { value: "unassigned", label: "Unassigned" },
  { value: "closed", label: "Closed" },
];

const PRIORITIES: Priority[] = ["P1", "P2", "P3", "P4"];

/**
 * The cases, most urgent first, with tabs and filters. Used on the overview, where the filter lives in the
 * address, and in the menu of an open case, where it does not.
 */
export function CaseList({ filter, onChange, idPrefix }: {
  filter: CaseFilter;
  onChange: (filter: CaseFilter) => void;
  idPrefix: string;
}) {
  const cases = useCaseList(filter.view, filter.q, filter.priority, filter.page);
  const selected = useParams().id;
  const items = cases.data?.items ?? [];
  const totalPages = cases.data ? Math.max(1, Math.ceil(cases.data.total / cases.data.pageSize)) : 1;
  const update = (change: Partial<CaseFilter>) => onChange({ ...filter, page: 0, ...change });

  return (
    <div className="flex min-h-0 flex-col">
      <div className="flex flex-col gap-3 pb-3">
        <div role="tablist" aria-label="Which cases" className="flex gap-1 rounded-lg bg-surface-2 p-1">
          {VIEWS.map((option) => (
            <button key={option.value} role="tab" type="button" aria-selected={filter.view === option.value}
              onClick={() => update({ view: option.value })}
              className={`flex-1 rounded-md px-2 py-1.5 text-[0.8125rem] font-medium transition-colors ${filter.view === option.value
                ? "bg-surface text-ink shadow-[0_1px_2px_rgb(6_25_31/0.12)]" : "text-ink-2 hover:text-ink"}`}>
              {option.label}
            </button>
          ))}
        </div>
        <div className="flex gap-2">
          <div className="relative flex-1">
            <label htmlFor={`${idPrefix}-search`} className="sr-only">Filter by player or case number</label>
            <Search aria-hidden className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-ink-3" />
            <input id={`${idPrefix}-search`} type="search" defaultValue={filter.q} placeholder="Player or case #…"
              onChange={(event) => update({ q: event.target.value.trim() })} autoComplete="off"
              className="field h-9 min-h-9 pl-8 text-[0.875rem]" />
          </div>
          <label htmlFor={`${idPrefix}-priority`} className="sr-only">Priority</label>
          <select id={`${idPrefix}-priority`} value={filter.priority}
            onChange={(event) => update({ priority: event.target.value as Priority | "" })}
            className="field h-9 min-h-9 w-auto py-1 text-[0.875rem]">
            <option value="">All priorities</option>
            {PRIORITIES.map((value) => <option key={value} value={value}>{PRIORITY_NAMES[value]}</option>)}
          </select>
        </div>
      </div>
      {cases.isPending ? <Loading label="Loading the cases…" /> : cases.isError ? <ErrorNote error={cases.error} />
        : items.length === 0 ? <EmptyCases filter={filter} /> : (
          <ol className="m-0 list-none border-t border-line p-0">
            {items.map((row) => (
              <li key={row.id}>
                <CaseItem row={row} selected={String(row.id) === selected} />
              </li>
            ))}
          </ol>
        )}
      {totalPages > 1 ? (
        <div className="flex items-center justify-between border-t border-line py-2 text-[0.8125rem] text-ink-2">
          <Button size="sm" variant="quiet" disabled={filter.page === 0}
            onClick={() => onChange({ ...filter, page: filter.page - 1 })}>Previous</Button>
          <span>Page {filter.page + 1} of {totalPages}</span>
          <Button size="sm" variant="quiet" disabled={filter.page + 1 >= totalPages}
            onClick={() => onChange({ ...filter, page: filter.page + 1 })}>Next</Button>
        </div>
      ) : null}
    </div>
  );
}

function CaseItem({ row, selected }: { row: CaseRow; selected: boolean }) {
  return (
    <Link to={`/cases/${row.id}`} aria-current={selected ? "page" : undefined}
      className={`flex gap-3 border-b border-line px-2 py-3 no-underline transition-colors
        ${selected ? "bg-teal-soft" : "hover:bg-surface-2"}`}>
      <PriorityEye score={row.score} priority={row.priority} />
      <span className="flex min-w-0 flex-1 flex-col gap-1.5">
        <span className="flex items-baseline justify-between gap-2">
          <span className="flex min-w-0 items-center gap-2">
            <span translate="no" className="truncate font-semibold">{row.player.name}</span>
            <OnlineDot online={row.online} />
          </span>
          <span className="shrink-0 text-xs text-ink-3">#{row.id}, <When at={row.openedAt} /></span>
        </span>
        <CaseChips row={row} />
        {row.reports > 0 || row.flags > 0 ? (
          <span className="dense text-[0.8125rem] text-ink-2">
            {[row.reports > 0 ? `${row.reports} ${row.reports === 1 ? "report" : "reports"}` : null,
              row.flags > 0 ? `${row.flags} ${row.flags === 1 ? "flag" : "flags"}` : null].filter(Boolean).join(", ")}
          </span>
        ) : null}
      </span>
    </Link>
  );
}

function EmptyCases({ filter }: { filter: CaseFilter }) {
  if (filter.q || filter.priority) {
    return <Empty title="No case matches">Clear the search or the priority filter to see all cases.</Empty>;
  }
  if (filter.view === "mine") {
    return <Empty title="You have no cases">Take a case from the open cases and it shows up here.</Empty>;
  }
  if (filter.view === "closed") {
    return <Empty title="No closed cases yet" />;
  }
  return <Empty title="Nothing waits">New reports, security bans and suspicious flags show up here.</Empty>;
}
