import { useQuery } from "@tanstack/react-query";
import {
  ArrowRightLeft, Flag, LogIn, LogOut, MessageSquare, ShieldAlert, Skull, Terminal, type LucideIcon,
} from "lucide-react";
import { Fragment, useState } from "react";
import { Link } from "react-router";
import { get, query } from "../../api/client";
import type { ContextEntry, ContextKind, MomentContext } from "../../api/types";
import { formatDateTime, formatSeconds } from "../../lib/format";
import { Empty, ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";

/** Where a timeline entry or report happened, to open the moment around it. */
export interface Moment {
  server: string;
  at: string;
  playerId: string;
  playerName: string;
}

const ICONS: Record<ContextKind, LucideIcon> = {
  chat: MessageSquare,
  command: Terminal,
  join: LogIn,
  quit: LogOut,
  game: Skull,
  flag: ShieldAlert,
  report: Flag,
};

const WINDOWS = [2, 5, 15];

/**
 * Everything on the server a few minutes before and after a moment: what everyone wrote and did, and who was
 * there. Shows who started an argument, or whether a kill came out of nowhere.
 */
export function MomentDialog({ moment, onClose }: { moment: Moment | null; onClose: () => void }) {
  return (
    <Dialog open={moment !== null} onClose={onClose} size="wide"
      title={moment ? `Around ${formatDateTime(moment.at)} on ${moment.server}` : ""}
      description="What everyone on the server wrote and did. Opening this is recorded in the audit log.">
      {moment ? <MomentView moment={moment} /> : null}
      <DialogActions>
        <Button variant="quiet" onClick={onClose}>Close</Button>
      </DialogActions>
    </Dialog>
  );
}

function MomentView({ moment }: { moment: Moment }) {
  const [minutes, setMinutes] = useState(5);
  const [onlyFocus, setOnlyFocus] = useState(false);
  const context = useQuery({
    queryKey: ["context", moment.server, moment.at, minutes],
    queryFn: () => get<MomentContext>(`/context${query({
      server: moment.server, at: moment.at, minutes, player: moment.playerId,
    })}`),
  });
  const data = context.data;
  const entries = (data?.entries ?? []).filter((entry) => !onlyFocus || entry.player?.id === moment.playerId);
  const momentTime = new Date(moment.at).getTime();
  const markerIndex = entries.findIndex((entry) => new Date(entry.at).getTime() > momentTime);

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <div role="group" aria-label="How far before and after" className="flex gap-1">
          {WINDOWS.map((value) => (
            <button key={value} type="button" aria-pressed={minutes === value} onClick={() => setMinutes(value)}
              className={`rounded-full border px-2.5 py-1 text-[0.8125rem] ${minutes === value
                ? "border-teal bg-teal-soft text-teal" : "border-line text-ink-2 hover:text-ink"}`}>
              ±{value} min
            </button>
          ))}
        </div>
        <label className="flex items-center gap-2 text-[0.875rem]">
          <input type="checkbox" checked={onlyFocus} onChange={(event) => setOnlyFocus(event.target.checked)}
            className="size-4 accent-[var(--teal)]" />
          Only {moment.playerName}
        </label>
      </div>

      {context.isPending ? <Loading label="Loading what happened…" /> : context.isError ? (
        <ErrorNote error={context.error} />
      ) : (
        <>
          <div className="flex flex-col gap-1.5">
            <h3>On {data!.server} at that moment</h3>
            {data!.present.length === 0 ? (
              <p className="text-ink-2">Nobody else was there, as far as Argos knows.</p>
            ) : (
              <ul className="m-0 flex list-none flex-wrap gap-1.5 p-0">
                {data!.present.map((player) => (
                  <li key={player.id}>
                    <Link to={`/players/${player.id}`} className={`inline-flex rounded px-1.5 py-0.5 text-[0.8125rem]
                      no-underline hover:underline ${player.id === moment.playerId
                        ? "bg-teal-soft font-semibold text-teal" : "bg-surface-2 text-ink"}`}>
                      {player.name}
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </div>
          {entries.length === 0 ? (
            <Empty title="Nothing happened in this window">Try a wider window above.</Empty>
          ) : (
            <ol className="m-0 flex max-h-[min(28rem,55dvh)] list-none flex-col overflow-y-auto rounded-md border
              border-line p-0">
              {entries.map((entry, index) => (
                <Fragment key={`${entry.kind}-${entry.at}-${index}`}>
                  {index === markerIndex ? <MomentMarker /> : null}
                  <MomentLine entry={entry} focus={entry.player?.id === moment.playerId} />
                </Fragment>
              ))}
              {markerIndex === -1 ? <MomentMarker /> : null}
            </ol>
          )}
          {data!.truncated ? (
            <p className="text-[0.8125rem] text-ink-3">Only the first {data!.entries.length} lines are shown; pick a
              narrower window to see the rest.</p>
          ) : null}
        </>
      )}
    </div>
  );
}

function MomentMarker() {
  return (
    <li aria-label="The moment you opened this from" className="flex items-center gap-2 px-3 py-1">
      <span aria-hidden className="h-0.5 flex-1 bg-teal" />
      <span className="text-xs font-semibold text-teal">this moment</span>
      <span aria-hidden className="h-0.5 flex-1 bg-teal" />
    </li>
  );
}

function MomentLine({ entry, focus }: { entry: ContextEntry; focus: boolean }) {
  const Icon = entry.kind === "game" && String(entry.data.type ?? "") === "teleport" ? ArrowRightLeft : ICONS[entry.kind];
  const said = entry.kind === "chat" || entry.kind === "command";
  return (
    <li className={`grid grid-cols-[4.25rem_1rem_minmax(0,1fr)] gap-x-2 border-b border-line px-3 py-1.5 last:border-0
      ${focus ? "bg-teal-soft/50" : ""}`}>
      <time dateTime={entry.at} className="pt-px text-[0.8125rem] text-ink-3">{formatSeconds(entry.at)}</time>
      <Icon aria-hidden className={`mt-0.5 size-4 ${entry.kind === "flag" ? "text-p3" : entry.kind === "report"
        ? "text-p2" : "text-ink-3"}`} />
      <p className="min-w-0 break-words">
        {entry.player ? (
          <Link to={`/players/${entry.player.id}`} className={`mr-1.5 no-underline hover:underline ${focus
            ? "font-semibold text-teal" : "font-medium"}`}>{entry.player.name}</Link>
        ) : null}
        {said ? <span>{entry.detail}</span> : (
          <>
            <span className="text-ink-2">{entry.title}</span>
            {entry.detail ? <span className="block text-[0.8125rem] text-ink-3">{entry.detail}</span> : null}
          </>
        )}
      </p>
    </li>
  );
}
