import { useInfiniteQuery } from "@tanstack/react-query";
import { X, ZoomIn } from "lucide-react";
import { useDeferredValue, useMemo, useRef, useState } from "react";
import type { Person, Timeline } from "../../core/contract";
import { read, search } from "../../core/http";
import { keyOf } from "../../core/query";
import { clockMinutes, dayName, moment } from "../../core/time";
import { CTRL, names, plural } from "../../core/words";
import { Button } from "../../kit/button";
import { Choice, Segments } from "../../kit/field";
import { LANES, laneOf, weightOf, type LaneKey } from "../../kit/lanes";
import { Failure, Waiting } from "../../kit/state";
import { Trace } from "../../kit/trace";
import { zoomed, type Stretch } from "../../kit/traceDraw";
import { visitsOf } from "./story";
import { Story } from "./storyList";

const PAGE = 2000;
const DAY = 86_400_000;

/** Everything known about a player over time, newest first; older pages come on demand. */
export function useActivity(player: string) {
  const path = `/players/${player}/timeline`;
  const query = useInfiniteQuery({
    queryKey: keyOf(path),
    queryFn: ({ pageParam }) => read<Timeline>(path + search({ limit: PAGE, before: pageParam })),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
    refetchInterval: 30_000,
  });
  const entries = useMemo(() => query.data?.pages.flatMap((page) => page.entries) ?? [], [query.data]);
  return { ...query, entries };
}

type Reach = "case" | "day" | "week" | "month" | "all";

interface ActivityProps {
  player: Person;
  /** The case this is shown in; the stretch of time it is about is offered as a range of its own. Open cases have no end. */
  about?: { id: number; from: number; to: number | null };
}

/** A stretch of time, `bare` where its day goes without saying. */
function within([from, to]: Stretch, bare: boolean): string {
  const end = to + 1;
  return `${bare ? clockMinutes(from) : moment(from)} to ${dayName(from) === dayName(to) ? clockMinutes(end) : moment(end)}`;
}

/** The trace and below it the same as a story; zooming in, picking a stretch or lanes above narrows the story. */
export function Activity({ player, about }: ActivityProps) {
  const activity = useActivity(player.id);
  const { entries } = activity;
  const [chosen, setReach] = useState<Reach | null>(about ? "case" : null);
  const [zoom, setZoom] = useState<Stretch | null>(null);
  const [view, setView] = useState(0);
  const [selection, setSelection] = useState<Stretch | null>(null);
  const [lanes, setLanes] = useState<ReadonlySet<LaneKey>>(new Set());
  const [order, setOrder] = useState<"newest" | "oldest">("newest");
  const [pointed, setPointed] = useState<number | null>(null);
  const plot = useRef<HTMLDivElement>(null);
  /** The buttons below the diagram go away with what they were for, so the keys go on in the diagram. */
  const letGo = () => {
    setSelection(null);
    plot.current?.focus({ preventScroll: true });
  };
  const [opened] = useState(() => Date.now());
  // Moves on with every answer of the Core, whose clock may be ahead of this one, so nothing new is cut off.
  const now = Math.max(activity.dataUpdatedAt || opened, entries.length ? Date.parse(entries[0]!.at) : 0);
  // A week, or everything when nothing is older than a day: the trace is there to be read, not to show an empty week.
  const oldest = entries.length ? Date.parse(entries[entries.length - 1]!.at) : now;
  const reach = chosen ?? (oldest > now - DAY ? "all" : "week");

  const all = useMemo<Stretch>(() => {
    const first = entries.length ? Date.parse(entries[entries.length - 1]!.at) : now - DAY;
    return [Math.min(first - (now - first) * 0.02, now - DAY / 24), now];
  }, [entries, now]);
  const own = useMemo<Stretch>(() => {
    switch (reach) {
      case "case": {
        // Starts with the first thing that happened, so a case that is minutes old does not end up as one thin line.
        const { from } = about!;
        const to = Math.min(about!.to ?? now, now);
        const start = Math.min(...entries.map(({ at }) => Date.parse(at)).filter((at) => at >= from), to - DAY / 96);
        return [Math.max(from, start - (to - start) * 0.04), to + (to - start) * 0.02];
      }
      case "day": return [now - DAY, now];
      case "month": return [now - 30 * DAY, now];
      case "all": return all;
      default: return [now - 7 * DAY, now];
    }
  }, [reach, all, entries, now, about]);
  const range = zoom ?? own;
  const widest = useMemo<Stretch>(() => [Math.min(all[0], own[0]), Math.max(all[1], own[1])], [all, own]);
  const look = (next: Stretch | null) => {
    if (next && next[0] <= widest[0] && next[1] >= widest[1]) {
      // All there is to see has a name of its own.
      setZoom(null);
      if (own[0] > widest[0] || own[1] < widest[1]) {
        setReach("all");
      }
    } else {
      setZoom(next);
    }
  };

  // What is below the diagram may come a moment later, so zooming stays smooth.
  const told = useDeferredValue(range);
  const listed = useMemo(() => {
    const [from, to] = selection ?? told;
    return entries.filter((entry) => {
      const at = Date.parse(entry.at);
      return at >= from && at <= to && (lanes.size === 0 || lanes.has(laneOf(entry.kind)));
    });
  }, [entries, selection, told, lanes]);

  const visits = useMemo(() => visitsOf(entries, now), [entries, now]);
  const counts = useMemo(() => {
    const [from, to] = told;
    const found: Record<LaneKey, number> = { online: visits.filter((visit) => visit.to >= from && visit.from <= to).length, talk: 0, game: 0, anticheat: 0, reports: 0, staff: 0 };
    for (const entry of entries) {
      const lane = laneOf(entry.kind);
      const when = Date.parse(entry.at);
      if (lane !== "online" && when >= from && when <= to) {
        found[lane] += weightOf(entry);
      }
    }
    return found;
  }, [entries, visits, told]);
  const ordered = useMemo(() => (order === "newest" ? listed : listed.toReversed()), [listed, order]);

  // Visits and changes of the server are headings of the story, not events in it.
  const [from, to] = selection ?? told;
  const alone = lanes.size === 1 && lanes.has("online");
  const tally = [
    ...(alone ? [] : [plural(listed.filter(({ kind }) => laneOf(kind) !== "online").length, "event")]),
    ...(lanes.size === 0 || lanes.has("online") ? [plural(visits.filter((visit) => visit.to >= from && visit.from <= to).length, "visit")] : []),
  ];

  if (activity.isPending) {
    return <Waiting lines={8} label="Loading activity" />;
  }
  if (activity.isError && entries.length === 0) {
    return <Failure error={activity.error} retry={() => void activity.refetch()} />;
  }
  const loadedFrom = entries.length ? Date.parse(entries[entries.length - 1]!.at) : now;
  const reachesBack = activity.hasNextPage && range[0] < loadedFrom;
  return (
    <div className="stack gap-4">
      <Trace plot={plot} view={String(view)} entries={entries} visits={visits} range={range} widest={widest} onRange={look} counts={counts} lanes={lanes} onLanes={setLanes}
        selection={selection} onSelect={setSelection} pointed={pointed} about={`Activity of ${player.name}`}>
        <Segments<Reach | "zoom"> label="Range" value={zoom ? "zoom" : reach} onChange={(next) => {
          if (next !== "zoom") {
            // The range someone zoomed in from is gone back to, another one is drawn anew.
            setView(next === reach ? view : view + 1);
            setZoom(null);
            setSelection(null);
            setReach(next);
          }
        }} options={[
          ...(about ? [{ value: "case" as const, label: "Around the case" }] : []),
          { value: "day", label: "24 hours" },
          { value: "week", label: "7 days" },
          { value: "month", label: "30 days" },
          { value: "all", label: "All" },
          ...(zoom ? [{ value: "zoom" as const, label: "Custom" }] : []),
        ]} />
      </Trace>
      {reachesBack ? (
        <div className="line">
          <span className="muted">Only the {plural(entries.length, "newest event")} are loaded, back to {moment(loadedFrom)}.</span>
          <Button small busy={activity.isFetchingNextPage} onClick={() => void activity.fetchNextPage()}>Load older</Button>
        </div>
      ) : null}
      <div className="filters">
        <div className="activity-tally">
          <span role="status">
            <span className="strong">{tally.join(", ")}</span>
            {selection || zoom ? <span className="soft"> from {within([from, to], !zoom && range[1] - range[0] < DAY)}</span> : null}
            {lanes.size ? <span className="muted">, only {names(LANES.filter(({ key }) => lanes.has(key)).map(({ label }) => label), 6)}</span> : null}
          </span>
          {selection || zoom || lanes.size ? null : <span className="muted small wide-only activity-hint">Drag over the diagram to pick a time, {CTRL} and scroll to zoom</span>}
        </div>
        {selection ? <Button small tone="quiet" icon={ZoomIn} onClick={() => { look(zoomed(selection, 1, 0.5, widest)); letGo(); }}>Zoom to it</Button> : null}
        {lanes.size || selection ? <Button small tone="quiet" icon={X} onClick={() => { setLanes(new Set()); letGo(); }}>Clear</Button> : null}
        <Choice<"newest" | "oldest"> label="Order" value={order} onChange={setOrder}
          options={[{ value: "newest", label: "Newest first" }, { value: "oldest", label: "Oldest first" }]} />
      </div>
      <Story entries={ordered} visits={visits} player={player} here={about?.id} complete={!activity.hasNextPage} onPoint={setPointed} />
    </div>
  );
}
