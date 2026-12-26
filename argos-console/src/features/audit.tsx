import { useInfiniteQuery } from "@tanstack/react-query";
import { X } from "lucide-react";
import { useMemo } from "react";
import { useSearchParams } from "react-router";
import { actionName } from "../core/auditWords";
import type { AuditPage, Person } from "../core/contract";
import { read, search } from "../core/http";
import { keyOf, useCore } from "../core/query";
import { localInput } from "../core/time";
import { Button } from "../kit/button";
import { Page, Panel } from "../kit/data";
import { Choice, SearchInput } from "../kit/field";
import { Empty, Failure, Waiting } from "../kit/state";
import { AuditList } from "./auditList";

const ANY = "any";
const ARGOS = "argos";
const FILTERS = ["who", "player", "action", "case", "from", "to", "q"] as const;

/** Every action of staff and of Argos itself, to search like a log. The filters are in the address, so a search can be shared. */
export function Audit() {
  const [params, setParams] = useSearchParams();
  const at = (name: (typeof FILTERS)[number]) => params.get(name) ?? "";
  const people = useCore<Person[]>("/audit/actors", { fresh: 300 });
  const actions = useCore<{ actions: string[] }>("/audit/actions", { fresh: 300 });
  const time = (value: string) => (value && !Number.isNaN(Date.parse(value)) ? new Date(value).toISOString() : null);
  const who = at("who");
  const path = `/audit${search({
    actor: who && who !== ARGOS ? who : null,
    automatic: who === ARGOS ? true : null,
    player: at("player"),
    action: at("action"),
    case: /^\d+$/.test(at("case")) ? at("case") : null,
    from: time(at("from")),
    to: time(at("to")),
    q: at("q"),
  })}`;
  const query = useInfiniteQuery({
    queryKey: keyOf(path),
    queryFn: ({ pageParam }) => read<AuditPage>(path + (pageParam === null ? "" : `${path.includes("?") ? "&" : "?"}before=${pageParam}`)),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
  });
  const set = (name: (typeof FILTERS)[number], value: string) => setParams((before) => {
    const after = new URLSearchParams(before);
    if (value) {
      after.set(name, value);
    } else {
      after.delete(name);
    }
    return after;
  }, { replace: true, preventScrollReset: true });
  const filtered = FILTERS.some((name) => at(name));
  const actionOptions = useMemo(() => [
    { value: ANY, label: "Anything" },
    ...(actions.data?.actions ?? []).map((action) => ({ value: action, label: actionName(action) })).sort((a, b) => a.label.localeCompare(b.label)),
  ], [actions.data]);
  const entries = query.data?.pages.flatMap((page) => page.entries) ?? [];
  return (
    <Page title="Audit log" tab="Audit log" about="What staff did and what Argos did by itself. Nobody can change or delete it here.">
      <div className="filters">
        <SearchInput label="Search details" value={at("q")} onChange={(next) => set("q", next)} />
        <Choice label="Who did it" prefix="By" value={who || ANY} onChange={(next) => set("who", next === ANY ? "" : next)}
          options={[{ value: ANY, label: "Anyone" }, { value: ARGOS, label: "Argos itself" }, ...(people.data ?? []).map(({ id, name }) => ({ value: id, label: name }))]} />
        <Choice label="What was done" prefix="Did" value={at("action") || ANY} onChange={(next) => set("action", next === ANY ? "" : next)} options={actionOptions} />
      </div>
      <div className="filters">
        <SearchInput label="About player" value={at("player")} onChange={(next) => set("player", next)} />
        <SearchInput label="Case number" value={at("case")} onChange={(next) => set("case", next.replace(/\D/g, ""))} />
        <label className="row"><span className="muted">From</span>
          <input type="datetime-local" className="input" value={at("from")} max={at("to") || localInput(new Date())} onChange={(event) => set("from", event.target.value)} /></label>
        <label className="row"><span className="muted">to</span>
          <input type="datetime-local" className="input" value={at("to")} min={at("from")} onChange={(event) => set("to", event.target.value)} /></label>
        {filtered ? <Button tone="quiet" icon={X} onClick={() => setParams({}, { replace: true, preventScrollReset: true })}>Clear</Button> : null}
      </div>
      <Panel>
        {query.isPending ? <Waiting lines={12} /> : query.isError ? <Failure error={query.error} retry={() => void query.refetch()} /> : entries.length ? (
          <div className="stack gap-4">
            <AuditList entries={entries} />
            {query.hasNextPage ? <div><Button busy={query.isFetchingNextPage} onClick={() => void query.fetchNextPage()}>Show older</Button></div> : <p className="muted">That is everything{filtered ? " that matches" : ""}.</p>}
          </div>
        ) : <Empty title="Nothing matches">Try a longer time or fewer filters.</Empty>}
      </Panel>
    </Page>
  );
}
