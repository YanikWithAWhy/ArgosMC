import { Flag, Gavel, Inbox, LogIn, MessageSquare, MessageSquareWarning, ShieldAlert, StickyNote, Terminal } from "lucide-react";
import { useState, type ComponentType } from "react";
import { Link } from "react-router";
import { useTimeline } from "../../api/queries";
import type { TimelineEntry, TimelineKind } from "../../api/types";
import { formatDate, formatTime } from "../../lib/format";
import { Empty, ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";

interface Filter {
  label: string;
  kinds: TimelineKind[];
}

const FILTERS: Filter[] = [
  { label: "Sessions", kinds: ["session"] },
  { label: "Punishments", kinds: ["punishment"] },
  { label: "Reports", kinds: ["report", "reported"] },
  { label: "Flags", kinds: ["flag"] },
  { label: "Cases and notes", kinds: ["case", "note"] },
  { label: "Chat", kinds: ["chat"] },
  { label: "Commands", kinds: ["command"] },
];

const ICONS: Record<TimelineKind, ComponentType<{ className?: string; "aria-hidden"?: boolean }>> = {
  session: LogIn,
  punishment: Gavel,
  report: Flag,
  reported: MessageSquareWarning,
  flag: ShieldAlert,
  note: StickyNote,
  case: Inbox,
  chat: MessageSquare,
  command: Terminal,
};

const TONES: Partial<Record<TimelineKind, string>> = {
  punishment: "text-p1",
  report: "text-p2",
  flag: "text-p3",
  case: "text-teal",
};

/** Everything Argos knows about a player, newest first, grouped by day. */
export function Timeline({ playerId }: { playerId: string }) {
  const [hidden, setHidden] = useState<string[]>([]);
  const kinds = FILTERS.filter((filter) => !hidden.includes(filter.label)).flatMap((filter) => filter.kinds);
  const timeline = useTimeline(playerId, kinds);
  const entries = timeline.data?.pages.flatMap((page) => page.entries) ?? [];

  function toggle(label: string) {
    setHidden((current) => current.includes(label) ? current.filter((value) => value !== label) : [...current, label]);
  }

  return (
    <div className="flex flex-col gap-4">
      <div role="group" aria-label="Show in the timeline" className="flex flex-wrap gap-1.5">
        {FILTERS.map((filter) => {
          const on = !hidden.includes(filter.label);
          return (
            <button key={filter.label} type="button" aria-pressed={on} onClick={() => toggle(filter.label)}
              className={`rounded-full border px-2.5 py-1 text-[0.8125rem] transition-colors ${on
                ? "border-teal bg-teal-soft text-teal" : "border-line text-ink-3 hover:text-ink"}`}>
              {filter.label}
            </button>
          );
        })}
      </div>
      {kinds.length === 0 ? (
        <Empty title="Everything is filtered out">Switch on at least one kind of entry above.</Empty>
      ) : timeline.isPending ? (
        <Loading label="Loading the timeline…" />
      ) : timeline.isError ? (
        <ErrorNote error={timeline.error} />
      ) : entries.length === 0 ? (
        <Empty title="Nothing recorded yet">Sessions, reports, flags and punishments show up here.</Empty>
      ) : (
        <>
          <ol className="m-0 flex list-none flex-col p-0">
            {entries.map((entry, index) => {
              const day = formatDate(entry.at);
              const previous = entries[index - 1];
              return (
                <li key={`${entry.kind}-${entry.at}-${index}`} className="[contain-intrinsic-size:auto_3.5rem] [content-visibility:auto]">
                  {!previous || formatDate(previous.at) !== day ? (
                    <h3 className="dense sticky top-[3.75rem] z-10 bg-bg/95 py-1.5 text-[0.8125rem] font-semibold text-ink-2">
                      {day}
                    </h3>
                  ) : null}
                  <TimelineItem entry={entry} />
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

function TimelineItem({ entry }: { entry: TimelineEntry }) {
  const Icon = ICONS[entry.kind];
  const caseId = typeof entry.data.caseId === "number" ? entry.data.caseId : null;
  const server = typeof entry.data.server === "string" ? entry.data.server : null;
  const other = entry.data.player as { id?: string; name?: string } | undefined;
  return (
    <div className="grid grid-cols-[3.25rem_1.25rem_minmax(0,1fr)] gap-x-2 py-1.5">
      <time dateTime={entry.at} className="pt-px text-[0.8125rem] text-ink-3">{formatTime(entry.at)}</time>
      <Icon aria-hidden className={`mt-0.5 size-4 ${TONES[entry.kind] ?? "text-ink-3"}`} />
      <div className="flex min-w-0 flex-col">
        <p className={entry.kind === "chat" || entry.kind === "command" ? "" : "font-medium"}>
          {entry.kind === "chat" || entry.kind === "command" ? (
            <span className="break-words">{entry.detail}</span>
          ) : (
            entry.title
          )}
        </p>
        {entry.kind !== "chat" && entry.kind !== "command" && entry.detail ? (
          <p className="whitespace-pre-line break-words text-[0.875rem] text-ink-2">{entry.detail}</p>
        ) : null}
        <p className="dense flex flex-wrap gap-x-3 text-[0.8125rem] text-ink-3">
          {server ? <span>on {server}</span> : null}
          {entry.kind === "flag" ? <FlagMeta data={entry.data} /> : null}
          {other?.id ? <Link to={`/players/${other.id}`} className="link">{other.name}</Link> : null}
          {caseId !== null ? <Link to={`/cases/${caseId}`} className="link">case #{caseId}</Link> : null}
        </p>
      </div>
    </div>
  );
}

function FlagMeta({ data }: { data: Record<string, unknown> }) {
  return (
    <>
      <span>level {Math.round(Number(data.violations ?? 0) * 10) / 10}</span>
      {data.ping !== null && data.ping !== undefined ? <span>{String(data.ping)} ms ping</span> : null}
      {data.experimental ? <span>experimental check</span> : null}
      {data.silent ? <span title="This check is still in silent mode; its flags count for nothing yet">silent check</span> : null}
    </>
  );
}
