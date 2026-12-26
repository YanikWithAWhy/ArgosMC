import { ArrowUpRight, Hand, X } from "lucide-react";
import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router";
import type { CaseDetail, CaseRow, Page as PageOf, Priority } from "../../core/contract";
import { search, send } from "../../core/http";
import { useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { Ago, span } from "../../core/time";
import { ORIGIN, PRIORITIES, PRIORITY, plural } from "../../core/words";
import { Button, ButtonLink, IconButton } from "../../kit/button";
import { Fact, Facts, Page, Pager, Panel } from "../../kit/data";
import { Choice, SearchInput, Segments } from "../../kit/field";
import { CaseState, Go, Online, PlayerLink, PriorityMark, Who } from "../../kit/marks";
import { AnimatePresence, Swap, arrive, leave, m } from "../../kit/motion";
import { Empty, Loaded } from "../../kit/state";
import { checkPage } from "../../shell/places";
import { OnRecord } from "./side";
import { CaseTable, Signals } from "./table";

type View = "open" | "mine" | "unassigned" | "closed" | "all";
const VIEWS: { value: View; label: string }[] = [
  { value: "open", label: "Open" },
  { value: "mine", label: "Mine" },
  { value: "unassigned", label: "Unassigned" },
  { value: "closed", label: "Closed" },
  { value: "all", label: "All" },
];
const EMPTY: Record<View, [string, string]> = {
  open: ["No open cases", "Reports, anticheat flags and Panoptes open cases by themselves."],
  mine: ["You have no cases", "Take one from the unassigned cases to work on it."],
  unassigned: ["Every open case has someone on it", "New ones show up here first."],
  closed: ["No case is closed yet", "Decided cases stay here with their verdict."],
  all: ["No cases yet", "Reports, anticheat flags and Panoptes open cases by themselves."],
};

const wide = window.matchMedia("(width >= 80rem)");
function useWide() {
  const [matches, setMatches] = useState(wide.matches);
  useEffect(() => {
    const listen = () => setMatches(wide.matches);
    wide.addEventListener("change", listen);
    return () => wide.removeEventListener("change", listen);
  }, []);
  return matches;
}

export function Queue() {
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const roomy = useWide();
  const view = VIEWS.find(({ value }) => value === params.get("view"))?.value ?? "open";
  const priority = PRIORITIES.find((one) => one === params.get("priority")) ?? null;
  const q = params.get("q") ?? "";
  const page = Math.max(0, Number(params.get("page")) || 0);
  const picked = roomy ? Number(params.get("look")) || null : null;
  const cases = useCore<PageOf<CaseRow>>(`/cases${search({ view, q, priority, page })}`, { every: 10, keep: true });

  const set = (next: Record<string, string | null>, replace = true) => setParams((before) => {
    const after = new URLSearchParams(before);
    if (!("page" in next) && !("look" in next)) {
      after.delete("page");
      after.delete("look");
    }
    for (const [name, value] of Object.entries(next)) {
      if (value) {
        after.set(name, value);
      } else {
        after.delete(name);
      }
    }
    return after;
  }, { replace, preventScrollReset: true });

  const pick = (id: number) => {
    if (roomy) {
      set({ look: picked === id ? null : String(id) });
    } else {
      void navigate(`/cases/${id}`);
    }
  };

  return (
    <Page title="Cases" tab="Cases">
      <div className="filters">
        <Segments label="Which cases" value={view} onChange={(next) => set({ view: next === "open" ? null : next }, false)} options={VIEWS} />
        <SearchInput label="Search cases" placeholder="Case number or player" value={q} onChange={(next) => set({ q: next || null })} />
        <Choice<Priority | "any"> label="Priority" prefix="Priority" value={priority ?? "any"}
          onChange={(next) => set({ priority: next === "any" ? null : next })}
          options={[{ value: "any", label: "Any" }, ...PRIORITIES.map((one) => ({ value: one, label: PRIORITY[one].label }))]} />
      </div>
      <div className="queue" data-look={picked !== null || undefined}>
        <Panel flush className="queue-list">
          <Loaded query={cases} lines={10}>
            {(data) => data.items.length ? (
              <>
                <CaseTable rows={data.items} picked={picked} onPick={pick} />
                <Pager page={data.page} pageSize={data.pageSize} total={data.total} what="cases"
                  onPage={(next) => set({ page: next ? String(next) : null, look: null }, false)} />
              </>
            ) : q || priority ? (
              <Empty title="No case matches" action={<Button onClick={() => set({ q: null, priority: null })}>Clear filters</Button>}>
                Try another name or priority, or look in all cases.
              </Empty>
            ) : <Empty title={EMPTY[view][0]}>{EMPTY[view][1]}</Empty>}
          </Loaded>
        </Panel>
        <AnimatePresence>
          {picked !== null ? (
            <m.aside key="look" className="queue-look panel" aria-label="Preview"
              initial={{ opacity: 0, x: 28 }} animate={{ opacity: 1, x: 0, transition: arrive }} exit={{ opacity: 0, x: 28, transition: leave }}>
              <Swap id={picked}><Look id={picked} close={() => set({ look: null })} /></Swap>
            </m.aside>
          ) : null}
        </AnimatePresence>
      </div>
    </Page>
  );
}

/** Enough of a case to decide whether to open it, without leaving the queue. */
function Look({ id, close }: { id: number; close: () => void }) {
  const { me } = useSession();
  const navigate = useNavigate();
  const detail = useCore<CaseDetail>(`/cases/${id}`);
  const take = useAction(() => send<CaseDetail>(`/cases/${id}/assign`, { assignee: me.id }), {
    done: `Case #${id} is yours`, refresh: ["/cases", "/dashboard"], then: () => void navigate(`/cases/${id}`),
  });
  return (
    <Loaded query={detail} lines={7}>
      {({ summary: row, player, reports, flags, actions }) => (
        <div className="stack gap-4">
          <header className="row">
            <div className="grow">
              <h2 className="panel-title cut"><PlayerLink person={row.player} /></h2>
              <span className="soft">Case #{row.id}, opened <Ago at={row.openedAt} /></span>
            </div>
            <IconButton label="Close preview" icon={X} onClick={close} />
          </header>
          <div className="line gap-4">
            <PriorityMark priority={row.priority} />
            <CaseState row={row} />
            <Signals row={row} />
          </div>
          <div className="line">
            <ButtonLink to={`/cases/${id}`} tone={actions.take ? "plain" : "primary"} icon={ArrowUpRight}>Open case</ButtonLink>
            {actions.take ? <Button tone="primary" icon={Hand} busy={take.isPending} onClick={() => take.mutate()}>Take case</Button> : null}
          </div>
          <Facts>
            <Fact label="From">{ORIGIN[row.origin]}</Fact>
            <Fact label="Handled by">{row.assignee ? <Who person={row.assignee} /> : "Nobody"}</Fact>
            <Fact label="Now"><Online online={player.online} label /> {player.server ? `on ${player.server}` : null}</Fact>
            <Fact label="Playtime">{span(player.playtimeSeconds)}</Fact>
            <Fact label="Punishments"><OnRecord player={player.id} view="punishments" count={player.counts.punishments} one="earlier one" /></Fact>
          </Facts>
          {reports.length ? (
            <section className="stack gap-2">
              <h3>Latest reports</h3>
              <ul className="stack gap-2">
                {reports.slice(0, 3).map((report) => (
                  <li key={report.id}>
                    <span className="strong">{report.category}</span> <span className="muted">by <Who person={report.reporter} />, <Ago at={report.createdAt} /></span>
                    {report.comment ? <p className="soft break">{report.comment}</p> : null}
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          {flags.length ? (
            <section className="stack gap-2">
              <h3>Anticheat</h3>
              <ul className="stack gap-1">
                {flags.slice(0, 4).map((flag) => (
                  <li key={`${flag.source}-${flag.check}`} className="row">
                    <span className="grow cut"><Go to={checkPage(`${flag.source} ${flag.check}`)}>{flag.check}</Go> <span className="muted">{flag.source}</span></span>
                    <span className="muted">{plural(flag.flags, "flag")}</span>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
        </div>
      )}
    </Loaded>
  );
}
