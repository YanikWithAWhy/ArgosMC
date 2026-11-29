import { ChevronDown } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { SESSION_KINDS, useSessionEntries, useSessions, useTimeline, type TimeWindow } from "../../api/queries";
import type { PlayerRef, SessionSummary, TimelineEntry, TimelineKind } from "../../api/types";
import { formatDate, formatDateTime, formatDuration, formatSeconds, formatTime } from "../../lib/format";
import { Empty, ErrorNote, Loading, TextButton } from "../../ui/bits";
import { useSession } from "../../session/session";
import { Button } from "../../ui/Button";
import { ActivityGraph, GROUPS, iconOf, MOMENT_KINDS, type GraphMarker, type GroupId, type Range } from "./ActivityGraph";
import { MomentDialog, type Moment } from "./MomentDialog";

const DAY_MS = 86_400_000;
/** "Show in the list" shows this long before and after the moment. */
const AROUND_MS = 15 * 60_000;

const TONES: Partial<Record<TimelineKind, string>> = {
  punishment: "text-p1",
  report: "text-p2",
  flag: "text-p3",
  kill: "text-p2",
  filtered: "text-p2",
  case: "text-teal",
};

type View = "sessions" | "all";

/**
 * Everything Argos knows about a player. The window on top shows every event as a node in time, to move along, zoom,
 * filter and search; its chips choose what the window and the list show, and a node picked in it can narrow the list
 * to the time around it. By session, the list reads like a log of each visit: where they went and what they did, in
 * order. Everything shows all entries newest first.
 *
 * @param around what the window loads first, e.g. the two weeks before a case; the last 30 days if left out
 * @param markers moments to mark across the window, e.g. when the case was opened
 */
export function Timeline({ playerId, playerName, caseId, initialView = "sessions", around, markers }: {
  playerId: string;
  playerName: string;
  /** The case the timeline is shown in; marks set in the window belong to it. */
  caseId?: number;
  initialView?: View;
  around?: Range;
  markers?: GraphMarker[];
}) {
  const [view, setView] = useState<View>(initialView);
  const [moment, setMoment] = useState<Moment | null>(null);
  const [hidden, setHidden] = useState<GroupId[]>([]);
  const [zoom, setZoom] = useState<Range | null>(null);
  const showInList = (at: number) => {
    setZoom({ from: at - AROUND_MS, to: at + AROUND_MS, label: "Around a moment" });
    setView("all");
  };
  const [lastMonth] = useState<Range>(() => ({ from: Date.now() - 30 * DAY_MS, to: Date.now(), label: "Last 30 days" }));
  const kinds = GROUPS.filter((group) => !hidden.includes(group.id)).flatMap((group) => group.kinds);
  const stretch: TimeWindow | null = zoom
    ? { from: new Date(zoom.from).toISOString(), to: new Date(zoom.to).toISOString() } : null;
  const toggle = (id: GroupId) =>
    setHidden((current) => current.includes(id) ? current.filter((value) => value !== id) : [...current, id]);
  const openMoment = (entry: TimelineEntry, player: PlayerRef = { id: playerId, name: playerName }) => {
    const server = typeof entry.data.server === "string" ? entry.data.server : null;
    if (server) {
      setMoment({ server, at: entry.at, playerId: player.id, playerName: player.name });
    }
  };
  return (
    <div className="flex flex-col gap-4">
      <ActivityGraph playerId={playerId} playerName={playerName} caseId={caseId} around={around ?? lastMonth}
        markers={markers} hidden={hidden} onToggle={toggle} onMoment={openMoment} onShowInList={showInList} />
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <div role="group" aria-label="Show the timeline" className="flex w-fit rounded-md border border-line-strong p-0.5">
        {([["sessions", "By session"], ["all", "Everything"]] as const).map(([value, label]) => (
          <button key={value} type="button" aria-pressed={view === value} onClick={() => setView(value)}
            className={`rounded px-3 py-1 text-[0.875rem] font-medium ${view === value
              ? "bg-teal text-on-teal" : "text-ink-2 hover:text-ink"}`}>
            {label}
          </button>
        ))}
        </div>
        {zoom ? (
          <p className="text-[0.8125rem] text-ink-2">
            Only {formatDateTime(stretch!.from)} to {formatDateTime(stretch!.to)}, around the moment picked above.{" "}
            <TextButton onClick={() => setZoom(null)}>Show all</TextButton>
          </p>
        ) : null}
      </div>
      {kinds.length === 0 ? (
        <Empty title="Everything is switched off">Switch on at least one kind of event under the window.</Empty>
      ) : view === "sessions"
        ? <SessionList playerId={playerId} kinds={kinds} stretch={stretch} onMoment={openMoment} />
        : <AllEntries playerId={playerId} kinds={kinds} stretch={stretch} onMoment={openMoment} />}
      <MomentDialog key={moment ? `${moment.server}-${moment.at}` : "none"} moment={moment} onClose={() => setMoment(null)} />
    </div>
  );
}

function AllEntries({ playerId, kinds, stretch, onMoment }: {
  playerId: string;
  kinds: TimelineKind[];
  stretch: TimeWindow | null;
  onMoment: (entry: TimelineEntry) => void;
}) {
  const timeline = useTimeline(playerId, kinds, stretch);
  const entries = timeline.data?.pages.flatMap((page) => page.entries) ?? [];

  return (
    <div className="flex flex-col gap-4">
      {timeline.isPending ? (
        <Loading label="Loading the timeline…" />
      ) : timeline.isError ? (
        <ErrorNote error={timeline.error} />
      ) : entries.length === 0 ? (
        stretch ? <Empty title="Nothing in this stretch">Pick another node in the window, or show all.</Empty>
          : <Empty title="Nothing recorded yet">Sessions, reports, flags and punishments show up here.</Empty>
      ) : (
        <>
          <ol className="m-0 flex list-none flex-col p-0">
            {entries.map((entry, index) => {
              const day = formatDate(entry.at);
              const previous = entries[index - 1];
              return (
                <li key={`${entry.kind}-${entry.at}-${index}`} className="[contain-intrinsic-size:auto_3.5rem] [content-visibility:auto]">
                  {!previous || formatDate(previous.at) !== day ? (
                    <h3 className="dense sticky top-[var(--top-bar-height,3.75rem)] z-10 bg-bg/95 py-1.5 text-[0.8125rem]
                      font-semibold text-ink-2 md:top-[calc(var(--top-bar-height,3.75rem)+var(--case-bar-height,0px))]">
                      {day}
                    </h3>
                  ) : null}
                  <TimelineItem entry={entry} onMoment={onMoment} />
                </li>
              );
            })}
          </ol>
          {timeline.hasNextPage ? (
            <div>
              <Button size="sm" pending={timeline.isFetchingNextPage} onClick={() => void timeline.fetchNextPage()}>
                Show older entries
              </Button>
            </div>
          ) : null}
        </>
      )}
    </div>
  );
}

function SessionList({ playerId, kinds, stretch, onMoment }: {
  playerId: string;
  kinds: TimelineKind[];
  stretch: TimeWindow | null;
  onMoment: (entry: TimelineEntry) => void;
}) {
  const sessions = useSessions(playerId, stretch?.to ?? null);
  const loaded = sessions.data?.pages.flatMap((page) => page.sessions) ?? [];
  // Within a stretch: the sessions that overlap it. They come newest first, so once one began before the stretch,
  // older pages hold nothing more.
  const items = stretch ? loaded.filter((session) => session.endedAt === null || session.endedAt >= stretch.from) : loaded;
  const more = sessions.hasNextPage && (!stretch || (loaded.at(-1)?.startedAt ?? "") >= stretch.from);
  const entryKinds = SESSION_KINDS.filter((kind) => kinds.includes(kind));
  if (sessions.isPending) {
    return <Loading label="Loading the sessions…" />;
  }
  if (sessions.isError) {
    return <ErrorNote error={sessions.error} />;
  }
  if (items.length === 0) {
    return stretch ? <Empty title="No sessions in this stretch">Pick another node in the window, or show all.</Empty>
      : <Empty title="No sessions yet">Each visit to the network shows up here with its events.</Empty>;
  }
  return (
    <div className="flex flex-col gap-3">
      <ol className="m-0 flex list-none flex-col gap-2 p-0">
        {items.map((session, index) => (
          <li key={session.startedAt}>
            <SessionCard playerId={playerId} session={session} kinds={entryKinds} startOpen={index === 0}
              onMoment={onMoment} />
          </li>
        ))}
      </ol>
      {more ? (
        <div>
          <Button size="sm" pending={sessions.isFetchingNextPage} onClick={() => void sessions.fetchNextPage()}>
            Show older sessions
          </Button>
        </div>
      ) : null}
    </div>
  );
}

function SessionCard({ playerId, session, kinds, startOpen, onMoment }: {
  playerId: string;
  session: SessionSummary;
  kinds: TimelineKind[];
  startOpen: boolean;
  onMoment: (entry: TimelineEntry) => void;
}) {
  const [open, setOpen] = useState(startOpen);
  const entries = useSessionEntries(playerId, session.startedAt, session.endedAt, kinds, open);
  const length = session.endedAt
    ? Math.round((new Date(session.endedAt).getTime() - new Date(session.startedAt).getTime()) / 1000)
    : null;
  const counts: [number, string, string][] = [
    [session.chat, session.chat === 1 ? "chat line" : "chat lines", "text-ink-2"],
    [session.commands, session.commands === 1 ? "command" : "commands", "text-ink-2"],
    [session.game, session.game === 1 ? "game event" : "game events", "text-ink-2"],
    [session.flags, session.flags === 1 ? "flag" : "flags", "text-p3"],
    [session.reports, session.reports === 1 ? "report" : "reports", "text-p2"],
  ];
  const panelId = `session-${session.startedAt}`;
  // Oldest first inside a session: it reads like a log of the visit.
  const lines = [...(entries.data?.entries ?? [])].reverse();
  return (
    <div className="rounded-lg border border-line bg-surface">
      <button type="button" aria-expanded={open} aria-controls={panelId} onClick={() => setOpen(!open)}
        className="flex w-full flex-wrap items-start gap-x-4 gap-y-1 rounded-lg px-4 py-3 text-left hover:bg-surface-2">
        <span className="flex min-w-[12rem] flex-1 flex-col gap-0.5">
          <span className="font-semibold">
            {formatDate(session.startedAt)}, {formatTime(session.startedAt)}
            {session.endedAt ? `–${formatTime(session.endedAt)}` : ""}
            <span className="ml-2 font-normal text-ink-2">
              {length === null ? "still online" : formatDuration(length)}
            </span>
          </span>
          <span className="text-[0.8125rem] text-ink-2">
            {session.servers.length > 0 ? session.servers.join(" → ") : "no game server recorded"}
            {session.brand ? `, ${session.brand}` : ""}
            {session.via ? `, through ${session.via}` : ""}
          </span>
        </span>
        <span className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[0.8125rem]">
          {counts.filter(([count]) => count > 0).map(([count, label, tone]) => (
            <span key={label} className={tone}><span className="font-semibold">{count}</span> {label}</span>
          ))}
          <ChevronDown aria-hidden className={`size-4 text-ink-3 transition-transform ${open ? "rotate-180" : ""}`} />
        </span>
      </button>
      {open ? (
        <div id={panelId} className="border-t border-line px-4 py-2">
          {kinds.length === 0 ? (
            <p className="py-2 text-ink-2">All session events are switched off under the window.</p>
          ) : entries.isPending ? <Loading /> : entries.isError ? <ErrorNote error={entries.error} /> : lines.length === 0 ? (
            <p className="py-2 text-ink-2">
              {kinds.length < SESSION_KINDS.length ? "Nothing of the kinds switched on was recorded in this session."
                : "Nothing was recorded in this session."}
            </p>
          ) : (
            <ol className="m-0 flex list-none flex-col p-0">
              {lines.map((entry, index) => (
                <li key={`${entry.kind}-${entry.at}-${index}`}>
                  <TimelineItem entry={entry} onMoment={onMoment} seconds />
                </li>
              ))}
            </ol>
          )}
          {entries.data?.next ? (
            <p className="py-2 text-[0.8125rem] text-ink-3">
              This session has more entries than fit here. Switch to Everything to page through them.
            </p>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

function TimelineItem({ entry, onMoment, seconds = false }: {
  entry: TimelineEntry;
  onMoment: (entry: TimelineEntry) => void;
  seconds?: boolean;
}) {
  const { can } = useSession();
  const Icon = iconOf(entry);
  const caseId = typeof entry.data.caseId === "number" ? entry.data.caseId : null;
  const server = typeof entry.data.server === "string" ? entry.data.server : null;
  const place = typeof entry.data.place === "string" ? entry.data.place : null;
  const other = entry.data.player as { id?: string; name?: string } | undefined;
  const said = entry.kind === "chat" || entry.kind === "command";
  return (
    <div className="group grid grid-cols-[4rem_1.25rem_minmax(0,1fr)] gap-x-2 py-1.5">
      <time dateTime={entry.at} className="pt-px text-[0.8125rem] text-ink-3">
        {seconds ? formatSeconds(entry.at) : formatTime(entry.at)}
      </time>
      <Icon aria-hidden className={`mt-0.5 size-4 ${TONES[entry.kind] ?? "text-ink-3"}`} />
      <div className="flex min-w-0 flex-col">
        <p className={said ? "" : "font-medium"}>
          {said ? <span className="break-words">{entry.detail}</span> : entry.title}
        </p>
        {!said && entry.detail ? (
          <p className="whitespace-pre-line break-words text-[0.875rem] text-ink-2">{entry.detail}</p>
        ) : null}
        <p className="dense flex flex-wrap gap-x-3 text-[0.8125rem] text-ink-3">
          {server ? <span>on {server}</span> : null}
          {place ? <span>at {place}</span> : null}
          {entry.kind === "flag" ? <FlagMeta data={entry.data} /> : null}
          {other?.id ? <Link to={`/players/${other.id}`} className="link">{other.name}</Link> : null}
          {caseId !== null ? <Link to={`/cases/${caseId}`} className="link">case #{caseId}</Link> : null}
          {server && MOMENT_KINDS.has(entry.kind) && can("players.moment") ? (
            <button type="button" onClick={() => onMoment(entry)} className="link text-left">
              Around this moment
            </button>
          ) : null}
        </p>
      </div>
    </div>
  );
}

function FlagMeta({ data }: { data: Record<string, unknown> }) {
  return (
    <>
      <span title="The anticheat’s suspicion, on its own scale for this kind of cheat">
        severity {Math.round(Number(data.violations ?? 0) * 10) / 10}
      </span>
      {data.ping !== null && data.ping !== undefined ? (
        <span title="The player’s connection delay at that moment">ping {String(data.ping)} ms</span>
      ) : null}
      {data.experimental ? <span title="A new check that can still be wrong">test check</span> : null}
      {data.silent ? <span title="This check is still on trial (silent mode): its flags are shown, but do not count yet">not counted</span> : null}
    </>
  );
}
