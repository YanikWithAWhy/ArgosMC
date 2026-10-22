import { Link, useSearchParams } from "react-router";
import type { QueueView } from "../api/queries";
import { useDashboard } from "../api/queries";
import type { Priority } from "../api/types";
import { PRIORITY_NAMES } from "../lib/format";
import { ErrorNote, Loading } from "../ui/bits";
import { GlobalSearch } from "../ui/GlobalSearch";
import { PriorityTag } from "../ui/PriorityEye";
import { CaseList, type CaseFilter } from "./cases/CaseList";

const PRIORITY_HINTS: Record<Priority, string> = {
  P1: "act now",
  P2: "today",
  P3: "soon",
  P4: "when there is time",
};

/**
 * Where the shift starts: one search for everything, what waits and how urgent, and the cases themselves, most
 * urgent first. A case opens on its own page.
 */
export function OverviewPage() {
  const dashboard = useDashboard();
  const [params, setParams] = useSearchParams();
  const filter: CaseFilter = {
    view: (params.get("view") as QueueView | null) ?? "open",
    q: params.get("q") ?? "",
    priority: (params.get("priority") as Priority | null) ?? "",
    page: Number(params.get("page") ?? 0),
  };

  function setFilter(next: CaseFilter) {
    const search = new URLSearchParams();
    if (next.view !== "open") {
      search.set("view", next.view);
    }
    if (next.q) {
      search.set("q", next.q);
    }
    if (next.priority) {
      search.set("priority", next.priority);
    }
    if (next.page > 0) {
      search.set("page", String(next.page));
    }
    setParams(search, { replace: true });
  }

  const data = dashboard.data;
  const priorities: Priority[] = ["P1", "P2", "P3", "P4"];
  return (
    <div className="mx-auto flex w-full max-w-6xl flex-col gap-8 px-4 pb-16 pt-8">
      <div className="flex flex-col gap-4">
        <h1 className="text-[1.875rem]">
          {!data ? "Overview" : data.openCases === 0 ? "Nothing waits for you."
            : `${data.openCases} ${data.openCases === 1 ? "case waits" : "cases wait"}.`}
        </h1>
        <GlobalSearch />
        {data ? (
          <p className="max-w-[72ch] text-ink-2">
            {data.mine > 0 ? `${data.mine} of them ${data.mine === 1 ? "is" : "are"} yours. ` : ""}
            {data.unassigned > 0 ? `${data.unassigned} ${data.unassigned === 1 ? "is" : "are"} unassigned. ` : ""}
            {data.securityBans > 0 ? `${data.securityBans} ${data.securityBans === 1 ? "account is" : "accounts are"} locked by a security ban until reviewed.` : ""}
            {data.pendingAccess ? (
              <> <Link to="/manage/staff" className="link">
                {data.pendingAccess} {data.pendingAccess === 1 ? "staff member waits" : "staff members wait"} for Console access.
              </Link></>
            ) : null}
          </p>
        ) : null}
      </div>

      {dashboard.isError ? <ErrorNote error={dashboard.error} /> : null}
      {data ? (
        <ul aria-label="Open cases by priority" className="m-0 grid list-none grid-cols-2 gap-px overflow-hidden rounded-xl
          border border-line bg-line p-0 md:grid-cols-4">
          {priorities.map((priority) => (
            <li key={priority} className="bg-surface">
              <button type="button" onClick={() => setFilter({ view: "open", q: "", priority: filter.priority === priority ? "" : priority, page: 0 })}
                aria-pressed={filter.priority === priority}
                className={`flex w-full flex-col items-start gap-1 p-4 text-left hover:bg-surface-2
                  ${filter.priority === priority ? "bg-teal-soft" : ""}`}>
                <span className="flex items-center gap-2"><PriorityTag priority={priority} />
                  <span className="text-[0.8125rem] text-ink-3">{PRIORITY_HINTS[priority]}</span></span>
                <span className="wide text-[2rem] font-semibold leading-none">{data.byPriority[priority] ?? 0}</span>
                <span className="sr-only">{PRIORITY_NAMES[priority]} priority cases</span>
              </button>
            </li>
          ))}
        </ul>
      ) : <Loading />}

      <div className="grid gap-10 lg:grid-cols-[minmax(0,1fr)_17rem]">
        <section aria-labelledby="cases-heading" className="flex min-w-0 flex-col gap-3">
          <h2 id="cases-heading">Cases</h2>
          <CaseList filter={filter} onChange={setFilter} idPrefix="overview" />
        </section>
        {data ? (
          <section aria-labelledby="network" className="flex flex-col gap-3">
            <h2 id="network">Network</h2>
            <dl className="m-0 flex flex-col gap-2.5">
              <Stat label="Players online" value={data.playersOnline} />
              <Stat label="Reports in 24 hours" value={data.reportsToday} />
              <Stat label="Anticheat flags in the last hour" value={data.flagsLastHour} />
              <Stat label="Servers connected" value={`${data.serversConnected} of ${data.serversTotal}`} />
            </dl>
          </section>
        ) : null}
      </div>
    </div>
  );
}

function Stat({ label, value }: { label: string; value: number | string }) {
  return (
    <div className="flex items-baseline justify-between gap-3 border-b border-line pb-2">
      <dt className="text-ink-2">{label}</dt>
      <dd className="m-0 font-semibold">{value}</dd>
    </div>
  );
}
