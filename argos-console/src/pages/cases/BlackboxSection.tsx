import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Clapperboard, Gamepad2 } from "lucide-react";
import { useState } from "react";
import { get, post, query } from "../../api/client";
import { formatDateTime } from "../../lib/format";
import { ErrorNote, Loading, Section } from "../../ui/bits";
import { Button } from "../../ui/Button";

interface BlackboxSummary {
  id: number;
  at: string;
  server: string;
  trigger: "flag" | "report";
  detail: string | null;
  hits: number;
  replay: boolean;
}

interface Hit {
  t: number;
  other?: string;
  entity: string;
  distance: number;
  damage: number;
}

interface BlackboxRecording {
  id: number;
  data: {
    /** Missing in recordings from before in-game replays; their hits count from the first sample. */
    start?: number;
    end?: number;
    samples?: number[][];
    hits?: Hit[];
    hurt?: Hit[];
  };
}

/**
 * The player's blackbox recordings around the case: the minute before each flag or report, to watch again in game
 * with everyone who was near. The hits given and taken are here too, as numbers.
 */
export function BlackboxSection({ playerId, from, to }: { playerId: string; from: string; to: string | null }) {
  const list = useQuery({
    queryKey: ["blackbox", playerId, from, to],
    queryFn: () => get<BlackboxSummary[]>(`/players/${playerId}/blackbox${query({ from, to })}`),
  });
  const items = list.data ?? [];
  return (
    <Section title={`Blackbox (${items.length})`} id="case-blackbox">
      <p className="max-w-[64ch] text-ink-2">
        The minute before a flag or report. Prepare it on the server you are on, then watch it in game. It plays back in
        a world of its own with everyone who was nearby, and you return to where you were afterwards.
      </p>
      {list.isPending ? <Loading /> : list.isError ? <ErrorNote error={list.error} /> : items.length === 0 ? (
        <p className="text-ink-2">No recordings for this case.</p>
      ) : (
        <ul className="m-0 flex list-none flex-col gap-2 p-0">
          {items.map((item) => <Recording key={item.id} item={item} />)}
        </ul>
      )}
    </Section>
  );
}

interface ReplayState {
  state: "none" | "preparing" | "ready" | "watching" | "failed";
  progress: number;
  server: string | null;
  message: string | null;
}

function Recording({ item }: { item: BlackboxSummary }) {
  const [showHits, setShowHits] = useState(false);
  const client = useQueryClient();
  const key = ["blackbox", "replay", item.id];
  const replay = useQuery({
    queryKey: key,
    queryFn: () => get<ReplayState>(`/blackbox/${item.id}/replay`),
    enabled: item.replay,
    // While the server prepares, ask every second how far it got.
    refetchInterval: (current) => current.state.data?.state === "preparing" ? 1_000 : false,
  });
  const prepare = useMutation({
    mutationFn: () => post<ReplayState>(`/blackbox/${item.id}/prepare`),
    onSuccess: (state) => client.setQueryData(key, state),
  });
  const watch = useMutation({
    mutationFn: () => post<ReplayState>(`/blackbox/${item.id}/watch`),
    onSuccess: (state) => client.setQueryData(key, state),
  });
  const state = replay.data;
  const ready = state?.state === "ready" || state?.state === "watching";
  return (
    <li className="flex flex-col gap-2 rounded-md border border-line px-3 py-2">
      <div className="flex flex-wrap items-center gap-3">
        <Clapperboard aria-hidden className="size-4 text-teal" />
        <span className="font-medium">{item.trigger === "flag" ? "Flagged" : "Reported"}
          {item.detail ? <span className="font-normal text-ink-2">: {item.detail}</span> : null}</span>
        <span className="text-[0.8125rem] text-ink-3">{item.server}, {formatDateTime(item.at)}</span>
        <span className="ml-auto flex gap-1">
          {item.hits > 0 ? (
            <Button size="sm" variant="quiet" aria-expanded={showHits} onClick={() => setShowHits(!showHits)}>
              {showHits ? "Hide hits" : `${item.hits} ${item.hits === 1 ? "hit" : "hits"}`}
            </Button>
          ) : null}
          {ready ? (
            <Button size="sm" variant="primary" icon={<Gamepad2 aria-hidden className="size-4" />}
              pending={watch.isPending} onClick={() => watch.mutate()}>Watch in game</Button>
          ) : (
            <Button size="sm" variant="quiet" icon={<Gamepad2 aria-hidden className="size-4" />}
              disabled={!item.replay || state?.state === "preparing"} pending={prepare.isPending}
              title={item.replay ? undefined : "Recorded before in-game replays existed. Only the hits were kept."}
              onClick={() => prepare.mutate()}>Prepare in game</Button>
          )}
        </span>
      </div>
      {state?.state === "preparing" ? <Preparing state={state} /> : null}
      {state?.state === "ready" ? (
        <p role="status" className="text-[0.8125rem] text-ink-2">
          Ready on {state.server}. Watch in game takes you in at once; your things are kept until you are back.
        </p>
      ) : null}
      {state?.state === "watching" ? (
        <p role="status" className="text-[0.8125rem] text-ink-2">
          You are watching it on {state.server}. The red X in your hotbar takes you back.
        </p>
      ) : null}
      {state?.state === "failed" ? <ErrorNote>{state.message ?? "The replay could not be prepared."}</ErrorNote> : null}
      {prepare.isError ? <ErrorNote error={prepare.error} /> : null}
      {watch.isError ? <ErrorNote error={watch.error} /> : null}
      {showHits ? <Hits id={item.id} /> : null}
    </li>
  );
}

function Preparing({ state }: { state: ReplayState }) {
  const percent = Math.round(state.progress * 100);
  return (
    <div className="flex flex-col gap-1" role="status">
      <div className="flex justify-between text-[0.8125rem] text-ink-2">
        <span>Preparing on {state.server}: the recording, the replay world and the terrain around the start</span>
        <span className="tabular-nums">{percent} %</span>
      </div>
      <div className="h-1.5 overflow-hidden rounded-full bg-surface-2" role="progressbar" aria-valuemin={0}
        aria-valuemax={100} aria-valuenow={percent} aria-label="Preparing the replay">
        <div className="h-full rounded-full bg-teal transition-[width] duration-500" style={{ width: `${percent}%` }} />
      </div>
    </div>
  );
}

function Hits({ id }: { id: number }) {
  const recording = useQuery({ queryKey: ["blackbox", "recording", id], queryFn: () => get<BlackboxRecording>(`/blackbox/${id}`) });
  if (recording.isPending) {
    return <Loading />;
  }
  if (recording.isError) {
    return <ErrorNote error={recording.error} />;
  }
  const data = recording.data.data;
  // Times are since the start; the moment is the end, or the last sample of older recordings.
  const end = data.start !== undefined && data.end !== undefined ? data.end - data.start
    : data.samples?.[data.samples.length - 1]?.[0] ?? 0;
  return (
    <div className="grid gap-4 sm:grid-cols-2">
      <HitList title="Hits given" hits={data.hits ?? []} end={end} />
      <HitList title="Hits taken" hits={data.hurt ?? []} end={end} />
    </div>
  );
}

function HitList({ title, hits, end }: { title: string; hits: Hit[]; end: number }) {
  return (
    <div className="flex flex-col gap-1">
      <p className="text-[0.8125rem] font-medium">{title} ({hits.length})</p>
      {hits.length === 0 ? <p className="text-[0.8125rem] text-ink-3">None.</p> : (
        <table className="w-full text-left text-[0.875rem]">
          <thead className="text-[0.75rem] text-ink-3">
            <tr>
              <th className="py-0.5 pr-2 font-normal">Before</th>
              <th className="py-0.5 pr-2 font-normal">{title === "Hits given" ? "Target" : "From"}</th>
              <th className="py-0.5 pr-2 text-right font-normal">Distance</th>
              <th className="py-0.5 text-right font-normal">Damage</th>
            </tr>
          </thead>
          <tbody>
            {hits.slice(-30).map((hit, i) => (
              <tr key={i} className="border-t border-line">
                <td className="py-0.5 pr-2 text-ink-3">{seconds(hit.t - end)}</td>
                <td className="py-0.5 pr-2">{hit.other ?? hit.entity.toLowerCase().replace(/_/g, " ")}</td>
                <td className="py-0.5 pr-2 text-right tabular-nums">
                  {hit.distance >= 0 ? `${hit.distance.toFixed(2)} blocks` : "?"}
                </td>
                <td className="py-0.5 text-right tabular-nums">{hit.damage}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}

function seconds(ms: number): string {
  return `${ms <= 0 ? "−" : "+"}${(Math.abs(ms) / 1000).toFixed(1)} s`;
}
