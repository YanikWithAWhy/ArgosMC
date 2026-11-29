import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { Filter, Plus, Search, X as CloseIcon } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router";
import { get } from "../../api/client";
import type { AuditPage as Page, PlayerRef } from "../../api/types";
import { actionName, AUDIT_TOPICS, formatAuditValue, topicOf } from "../../lib/audit";
import { formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";

/*
 * Everything staff did, newest first. Filters are added from the lists and fields above the table and stand there as
 * labels, each with an x to take it away. Within one kind any of its values matches, and topics and actions count as
 * one kind, what happened; the kinds apply together. Everything lives in the address, so a filtered view can be passed
 * on as a link, and clicking a name, an action or a case in the table shows only that.
 */

/** Filters of which there can be several. */
type Many = "topic" | "action" | "actor" | "player" | "case";
const MANY: Many[] = ["topic", "action", "actor", "player", "case"];

/** In the staff filter: entries with nobody behind them. */
const ARGOS = "argos";

const DAY_MS = 86_400_000;
const isoDay = (date: Date) => new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 10);
const startOf = (day: string) => new Date(`${day}T00:00`);
const shortDay = (day: string) => startOf(day).toLocaleDateString("en-GB", { day: "numeric", month: "short" });

const PRESETS: [string, string, number][] = [["today", "Today", 0], ["7", "Last 7 days", 6], ["30", "Last 30 days", 29]];

/** The filters as the address holds them, and how to change them. */
function useFilters() {
  const [params, setParams] = useSearchParams();
  const write = (change: (next: URLSearchParams) => void) => {
    const next = new URLSearchParams(params);
    change(next);
    setParams(next, { replace: true, preventScrollReset: true });
  };
  return {
    all: (key: Many) => params.getAll(key),
    one: (key: "q" | "from" | "to") => params.get(key) ?? "",
    count: MANY.reduce((sum, key) => sum + params.getAll(key).length, 0)
      + (params.get("q") ? 1 : 0) + (params.get("from") || params.get("to") ? 1 : 0),
    add: (key: Many, value: string) => write((next) => {
      if (value && !next.getAll(key).includes(value)) {
        next.append(key, value);
      }
    }),
    remove: (key: Many, value: string) => write((next) => {
      const kept = next.getAll(key).filter((other) => other !== value);
      next.delete(key);
      kept.forEach((other) => next.append(key, other));
    }),
    /** Only this value of its kind; for an action, also no topics, since both say what happened. */
    only: (key: Many, value: string) => write((next) => {
      next.delete(key);
      if (key === "action") {
        next.delete("topic");
      }
      next.set(key, value);
    }),
    set: (changes: Partial<Record<"q" | "from" | "to", string>>) => write((next) => {
      for (const [key, value] of Object.entries(changes)) {
        if (value) {
          next.set(key, value);
        } else {
          next.delete(key);
        }
      }
    }),
    clear: () => setParams(new URLSearchParams(), { replace: true }),
  };
}

export default function AuditPage() {
  const { can } = useSession();
  const allowed = can("audit.view");
  const filters = useFilters();
  const actions = useQuery({ queryKey: ["audit", "actions"], queryFn: () => get<{ actions: string[] }>("/audit/actions"),
    enabled: allowed });
  const actors = useQuery({ queryKey: ["audit", "actors"], queryFn: () => get<PlayerRef[]>("/audit/actors"),
    enabled: allowed });
  const known = actions.data?.actions ?? [];
  const topics = filters.all("topic");
  const chosenActions = filters.all("action");
  const whoValues = filters.all("actor");
  const players = filters.all("player");
  const cases = filters.all("case").filter((value) => /^\d+$/.test(value));
  const q = filters.one("q");
  const from = filters.one("from");
  const to = filters.one("to");

  // What happened: the chosen actions and every known action of the chosen topics.
  const what = [...new Set([...chosenActions, ...known.filter((action) => topics.includes(topicOf(action)))])];
  const nothingFits = (topics.length > 0 || chosenActions.length > 0) && what.length === 0 && actions.isSuccess;

  const search = useMemo(() => {
    const params = new URLSearchParams();
    what.forEach((action) => params.append("actions", action));
    whoValues.filter((value) => value !== ARGOS).forEach((value) => params.append("actor", value));
    if (whoValues.includes(ARGOS)) {
      params.set("automatic", "true");
    }
    players.forEach((value) => params.append("player", value));
    cases.forEach((value) => params.append("case", value));
    if (q) {
      params.set("q", q);
    }
    if (from) {
      params.set("from", startOf(from).toISOString());
    }
    if (to) {
      params.set("to", new Date(startOf(to).getTime() + DAY_MS).toISOString());
    }
    return params.toString();
  }, [what.join(","), whoValues.join(","), players.join(","), cases.join(","), q, from, to]);

  const log = useInfiniteQuery({
    queryKey: ["audit", "log", search],
    queryFn: ({ pageParam }) => {
      const params = new URLSearchParams(search);
      if (pageParam !== null) {
        params.set("before", String(pageParam));
      }
      return get<Page>(`/audit${params.size > 0 ? `?${params}` : ""}`);
    },
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
    enabled: allowed && !nothingFits && (topics.length === 0 || actions.isSuccess),
  });

  if (!allowed) {
    return <p className="text-ink-2">Your role cannot read the audit log.</p>;
  }
  const entries = log.data?.pages.flatMap((page) => page.entries) ?? [];
  const nameOf = (id: string) => id === ARGOS ? "Argos by itself"
    : actors.data?.find((actor) => actor.id === id)?.name ?? `${id.slice(0, 8)}…`;
  const presetDays = (key: string) => PRESETS.find(([value]) => value === key)?.[2];
  const preset = !from && !to ? "" : !to ? PRESETS.find(([, , days]) =>
    from === isoDay(new Date(Date.now() - days * DAY_MS)))?.[0] ?? "custom" : "custom";
  const timeLabel = !from && !to ? null : preset && preset !== "custom" ? PRESETS.find(([value]) => value === preset)![1]
    : from && to ? `${shortDay(from)} to ${shortDay(to)}` : from ? `Since ${shortDay(from)}` : `Until ${shortDay(to)}`;

  const chips: { key: string; kind: string; label: string; remove: () => void }[] = [
    ...topics.map((topic) => ({ key: `topic-${topic}`, kind: "Topic", label: topic,
      remove: () => filters.remove("topic", topic) })),
    ...chosenActions.map((action) => ({ key: `action-${action}`, kind: "Action", label: actionName(action),
      remove: () => filters.remove("action", action) })),
    ...whoValues.map((id) => ({ key: `actor-${id}`, kind: "Staff", label: nameOf(id), remove: () => filters.remove("actor", id) })),
    ...players.map((player) => ({ key: `player-${player}`, kind: "Player", label: player,
      remove: () => filters.remove("player", player) })),
    ...cases.map((value) => ({ key: `case-${value}`, kind: "Case", label: `#${value}`, remove: () => filters.remove("case", value) })),
    ...(timeLabel ? [{ key: "time", kind: "Time", label: timeLabel, remove: () => filters.set({ from: "", to: "" }) }] : []),
    ...(q ? [{ key: "q", kind: "Search", label: `“${q}”`, remove: () => filters.set({ q: "" }) }] : []),
  ];

  return (
    <div className="flex flex-col gap-5">
      <div className="flex max-w-[64ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Audit log</h2>
        <p className="text-ink-2">Every punishment, verdict, login and change, with the staff member behind it.</p>
      </div>

      <section aria-label="Filters" className="flex flex-col gap-4 rounded-xl border border-line bg-surface p-4">
        <SearchField value={q} onChange={(value) => filters.set({ q: value })} />

        <div className="flex flex-col gap-2">
          <span className="text-[0.8125rem] font-medium">Add a filter</span>
          <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
            <AddSelect label="Topic" onAdd={(value) => filters.add("topic", value)}>
              {AUDIT_TOPICS.map((topic) => (
                <option key={topic} value={topic} disabled={topics.includes(topic)}>{topic}</option>
              ))}
            </AddSelect>
            <AddSelect label="Action" onAdd={(value) => filters.add("action", value)}>
              {AUDIT_TOPICS.map((topic) => {
                const options = known.filter((action) => topicOf(action) === topic)
                  .sort((a, b) => actionName(a).localeCompare(actionName(b)));
                return options.length === 0 ? null : (
                  <optgroup key={topic} label={topic}>
                    {options.map((value) => (
                      <option key={value} value={value} disabled={chosenActions.includes(value)}>{actionName(value)}</option>
                    ))}
                  </optgroup>
                );
              })}
            </AddSelect>
            <AddSelect label="Staff member" short="Staff" onAdd={(value) => filters.add("actor", value)}>
              <option value={ARGOS} disabled={whoValues.includes(ARGOS)}>Argos by itself</option>
              {(actors.data ?? []).map((actor) => (
                <option key={actor.id} value={actor.id} disabled={whoValues.includes(actor.id)}>{actor.name}</option>
              ))}
            </AddSelect>
            <AddField label="Player" placeholder="Player…" onAdd={(value) => filters.add("player", value)} />
            <AddField label="Case" placeholder="Case #…" numeric onAdd={(value) => filters.add("case", value)} />
            <select aria-label="Time" className="field w-full" value={preset}
              onChange={(event) => {
                const value = event.target.value;
                if (value === "") {
                  filters.set({ from: "", to: "" });
                } else if (value === "custom") {
                  filters.set({ from: from || isoDay(new Date(Date.now() - 6 * DAY_MS)), to: to || isoDay(new Date()) });
                } else {
                  filters.set({ from: isoDay(new Date(Date.now() - (presetDays(value) ?? 0) * DAY_MS)), to: "" });
                }
              }}>
              <option value="">Any time</option>
              {PRESETS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              <option value="custom">Custom range…</option>
            </select>
          </div>
          {preset === "custom" ? (
            <div className="unfold-open flex flex-wrap items-center gap-2 pt-1">
              <input type="date" aria-label="From" className="field w-44" value={from} max={to || isoDay(new Date())}
                onChange={(event) => filters.set({ from: event.target.value })} />
              <span className="text-ink-2">to</span>
              <input type="date" aria-label="To" className="field w-44" value={to} min={from || undefined}
                max={isoDay(new Date())} onChange={(event) => filters.set({ to: event.target.value })} />
            </div>
          ) : null}
        </div>

        <div className="flex flex-wrap items-center gap-2 border-t border-line pt-3">
          {chips.length === 0 ? (
            <span className="text-[0.875rem] text-ink-3">No filters: every entry is shown.</span>
          ) : (
            <ul aria-label="Active filters" className="m-0 flex flex-1 list-none flex-wrap gap-1.5 p-0">
              {chips.map((chip) => (
                <li key={chip.key} className="pop inline-flex items-center gap-1 rounded-full border border-teal/40
                  bg-teal-soft py-0.5 pl-2.5 pr-1 text-[0.8125rem] text-teal">
                  <span className="text-ink-3">{chip.kind}</span>
                  <span className="font-medium">{chip.label}</span>
                  <button type="button" onClick={chip.remove} aria-label={`Remove the filter ${chip.kind} ${chip.label}`}
                    className="grid size-5 place-items-center rounded-full text-teal/80 hover:bg-teal/15 hover:text-teal">
                    <CloseIcon aria-hidden className="size-3" />
                  </button>
                </li>
              ))}
            </ul>
          )}
          {chips.length > 1 ? (
            <Button size="sm" variant="quiet" className="ml-auto" onClick={filters.clear}>Clear all filters</Button>
          ) : null}
        </div>
      </section>

      {log.isError ? <ErrorNote error={log.error} /> : nothingFits || (log.isSuccess && entries.length === 0) ? (
        <Empty title={chips.length > 0 ? "No entries match these filters" : "Nothing logged yet"} />
      ) : log.isPending ? <Loading /> : (
        <div className="overflow-x-auto">
          <table className="dense w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">Time</th>
                <th scope="col" className="py-2 pr-4 font-medium">Staff member</th>
                <th scope="col" className="py-2 pr-4 font-medium">Action</th>
                <th scope="col" className="py-2 pr-4 font-medium">Concerning</th>
                <th scope="col" className="py-2 font-medium">Details</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((entry) => (
                <tr key={entry.id} className="group border-b border-line align-top">
                  <td className="whitespace-nowrap py-2 pr-4 text-ink-2">{formatDateTime(entry.at)}</td>
                  <td className="py-2 pr-4">
                    <FilterLink label={`Only entries by ${entry.actor?.name ?? "Argos by itself"}`}
                      onClick={() => filters.only("actor", entry.actor?.id ?? ARGOS)}>
                      {entry.actor ? entry.actor.name : <span className="text-ink-3">Argos</span>}
                    </FilterLink>
                  </td>
                  <td className="py-2 pr-4 font-medium">
                    <FilterLink label={`Only “${actionName(entry.action)}”`} onClick={() => filters.only("action", entry.action)}>
                      {actionName(entry.action)}
                    </FilterLink>
                  </td>
                  <td className="py-2 pr-4">
                    {entry.target ? (
                      <span className="inline-flex items-center gap-1">
                        <Link to={`/players/${entry.target.id}`} className="link">{entry.target.name}</Link>
                        <button type="button" title={`Only entries concerning ${entry.target.name}`}
                          aria-label={`Only entries concerning ${entry.target.name}`}
                          onClick={() => filters.only("player", entry.target!.name)}
                          className="rounded p-0.5 text-ink-3 opacity-0 transition-opacity hover:bg-surface-2 hover:text-ink
                            focus-visible:opacity-100 group-hover:opacity-100">
                          <Filter aria-hidden className="size-3.5" />
                        </button>
                      </span>
                    ) : "—"}
                  </td>
                  <td className="py-2 text-[0.8125rem] text-ink-2">
                    {entry.details ? Object.entries(entry.details).map(([key, value]) => (
                      <span key={key} className="mr-3 inline-block">
                        {key}:{" "}
                        {key === "case" && typeof value === "number" ? (
                          <button type="button" className="link" title={`Only entries about case #${value}`}
                            onClick={() => filters.only("case", String(value))}>#{value}</button>
                        ) : formatAuditValue(value)}
                      </span>
                    )) : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {log.hasNextPage ? (
        <div><Button size="sm" pending={log.isFetchingNextPage} onClick={() => void log.fetchNextPage()}>Show older entries</Button></div>
      ) : null}
    </div>
  );
}

/** A list that adds what is picked as a filter and goes back to its name, ready for the next one. */
function AddSelect({ label, short, onAdd, children }: {
  label: string;
  /** What the list shows while nothing is picked, when the label is too long for it */
  short?: string;
  onAdd: (value: string) => void;
  children: ReactNode;
}) {
  return (
    <select aria-label={`Add a filter: ${label}`} className="field w-full" value=""
      onChange={(event) => onAdd(event.target.value)}>
      <option value="">{short ?? label}…</option>
      {children}
    </select>
  );
}

/** A field whose text becomes a filter on Enter, or with its add button. */
function AddField({ label, placeholder, onAdd, numeric = false }: {
  label: string;
  placeholder: string;
  onAdd: (value: string) => void;
  numeric?: boolean;
}) {
  const [text, setText] = useState("");
  const add = () => {
    const value = text.trim();
    if (value) {
      onAdd(value);
      setText("");
    }
  };
  return (
    <span className="relative flex items-center">
      <input type="text" aria-label={`Add a filter: ${label}`} title={`${label}: type, then press Enter`}
        className="field w-full pr-9" value={text}
        placeholder={placeholder} inputMode={numeric ? "numeric" : undefined} autoComplete="off"
        onChange={(event) => setText(numeric ? event.target.value.replace(/\D/g, "") : event.target.value)}
        onKeyDown={(event) => {
          if (event.key === "Enter") {
            event.preventDefault();
            add();
          }
        }} />
      {text.trim() ? (
        <button type="button" onClick={add} aria-label={`Add ${label.toLowerCase()} ${text.trim()}`}
          className="pop absolute right-1.5 grid size-7 place-items-center rounded-md bg-teal text-on-teal hover:bg-teal-hover">
          <Plus aria-hidden className="size-4" />
        </button>
      ) : null}
    </span>
  );
}

/** The search, which filters once typing pauses. */
function SearchField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const id = useId();
  const [text, setText] = useState(value);
  const latest = useRef(onChange);
  latest.current = onChange;
  useEffect(() => setText(value), [value]);
  useEffect(() => {
    if (text.trim() === value) {
      return undefined;
    }
    const timer = window.setTimeout(() => latest.current(text.trim()), 350);
    return () => window.clearTimeout(timer);
  }, [text, value]);
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-[0.8125rem] font-medium">Search</label>
      <span className="relative flex items-center">
        <Search aria-hidden className="pointer-events-none absolute left-2.5 size-4 text-ink-3" />
        <input id={id} type="search" className="field w-full pl-8" value={text} autoComplete="off"
          placeholder="Details, names, ids" onChange={(event) => setText(event.target.value)}
          onKeyDown={(event) => { if (event.key === "Enter") { latest.current(text.trim()); } }} />
      </span>
    </div>
  );
}

/** A value in the table that shows only entries with it when clicked. */
function FilterLink({ label, onClick, children }: { label: string; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" title={label} onClick={onClick}
      className="rounded text-left decoration-dotted underline-offset-4 hover:underline">
      {children}
    </button>
  );
}
