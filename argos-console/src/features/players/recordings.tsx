import type { UseQueryResult } from "@tanstack/react-query";
import { Clapperboard, LoaderCircle, Play } from "lucide-react";
import { useState } from "react";
import type { Hit, Recording, RecordingSummary, ReplayState } from "../../core/contract";
import { send } from "../../core/http";
import { useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { When, clockTime } from "../../core/time";
import { plural, sentence } from "../../core/words";
import { Button } from "../../kit/button";
import { Fact, Facts, Table } from "../../kit/data";
import { m } from "../../kit/motion";
import { Sheet } from "../../kit/overlay";
import { Empty, Loaded, Note } from "../../kit/state";

const TRIGGER: Record<string, string> = { flag: "Anticheat flag", report: "Report", panoptes: "Panoptes rule" };

/** The minute before a flag or a report, as the server recorded it. */
export function Recordings({ query }: { query: UseQueryResult<RecordingSummary[]> }) {
  const [open, setOpen] = useState<RecordingSummary | null>(null);
  const [shown, setShown] = useState(false);
  return (
    <>
      <Loaded query={query} lines={4}>
        {(list) => list.length ? (
          <ul className="pick-list">
            {list.map((one) => (
              <li key={one.id}>
                <button type="button" className="pick" onClick={() => { setOpen(one); setShown(true); }}>
                  <Clapperboard size={17} className="muted" aria-hidden />
                  <span className="grow">
                    <span className="strong"><When at={one.at} /></span> <span className="muted">on {one.server}</span>
                    <span className="small soft pick-detail">{TRIGGER[one.trigger] ?? sentence(one.trigger)}{one.detail ? `: ${one.detail}` : ""}</span>
                  </span>
                  <span className="muted nowrap">{plural(one.hits, "hit")}</span>
                </button>
              </li>
            ))}
          </ul>
        ) : <Empty title="No recordings">Servers with the black box on keep the minute before every flag and report.</Empty>}
      </Loaded>
      <Sheet wide open={shown} onClose={() => setShown(false)} title="Black box recording" description={open ? <When at={open.at} /> : null}>
        {open ? <Details key={open.id} summary={open} /> : null}
      </Sheet>
    </>
  );
}

function Details({ summary }: { summary: RecordingSummary }) {
  const { may } = useSession();
  const recording = useCore<Recording>(`/blackbox/${summary.id}`, { fresh: 600 });
  return (
    <>
      {summary.replay && may("blackbox.watch") ? <Replay id={summary.id} /> : null}
      <Loaded query={recording} lines={7}>
        {({ data, server, trigger, detail }) => {
          const start = data.start ?? 0;
          return (
            <div className="stack gap-5">
              <Facts>
                <Fact label="Server">{server}{data.world ? `, world ${data.world}` : ""}</Fact>
                <Fact label="Recorded for">{TRIGGER[trigger] ?? sentence(trigger)}{detail ? `: ${detail}` : ""}</Fact>
                {data.players === undefined ? null : <Fact label="In the picture">{plural(data.players, "player")}{data.entities ? `, ${plural(data.entities, "other entity", "other entities")}` : ""}</Fact>}
              </Facts>
              <Hits title="Hits dealt" hits={data.hits ?? []} start={start} />
              <Hits title="Damage taken" hits={data.hurt ?? []} start={start} />
              {data.chat?.length ? (
                <section className="stack gap-2">
                  <h3>Chat</h3>
                  <ol className="transcript">
                    {data.chat.map((line, index) => <li key={index}><span className="muted">{line.time ? clockTime(line.time) : ""}</span> <span className="break">{line.message}</span></li>)}
                  </ol>
                </section>
              ) : null}
            </div>
          );
        }}
      </Loaded>
    </>
  );
}

function Hits({ title, hits, start }: { title: string; hits: Hit[]; start: number }) {
  if (hits.length === 0) {
    return null;
  }
  return (
    <section className="stack gap-2">
      <h3>{title}</h3>
      <Table label={title} head={[{ key: "time", label: "Time" }, { key: "who", label: "Who" }, { key: "reach", label: "Distance", className: "num" }, { key: "damage", label: "Damage", className: "num" }]}>
        {hits.map((hit, index) => (
          <tr key={index}>
            <td>{start ? clockTime(start + hit.t) : `${(hit.t / 1000).toFixed(1)} s`}</td>
            <td>{hit.other ?? sentence(hit.entity ?? "unknown")}</td>
            {/* Players normally reach three blocks; more is worth a look. */}
            <td className={`num${(hit.distance ?? 0) > 3.1 ? " strong tone-high" : ""}`}>{hit.distance === undefined ? "" : `${hit.distance.toFixed(2)} blocks`}</td>
            <td className="num">{hit.damage === undefined ? "" : hit.damage.toFixed(1)}</td>
          </tr>
        ))}
      </Table>
    </section>
  );
}

/** Watching it happens in game: the server prepares the replay, then the staff member steps in. */
function Replay({ id }: { id: number }) {
  const [asked, setAsked] = useState(false);
  const path = `/blackbox/${id}`;
  const state = useCore<ReplayState>(`${path}/replay`, { every: asked ? 1.5 : 20 });
  const prepare = useAction(() => send<ReplayState>(`${path}/prepare`), { refresh: [path], then: () => setAsked(true) });
  const watch = useAction(() => send<ReplayState>(`${path}/watch`), { done: "Go to the game, the replay starts", refresh: [path] });
  const now = state.data;
  const preparing = now?.state === "preparing";
  return (
    <div className="replay">
      {preparing ? (
        <div className="stack gap-2 grow" role="status">
          <p className="row"><span className="spin" aria-hidden><LoaderCircle size={16} /></span>{now.server} prepares the replay, {Math.round(now.progress * 100)}%</p>
          <span className="progress" aria-hidden><m.span animate={{ scaleX: now.progress }} initial={false} transition={{ duration: 0.4, ease: "linear" }} /></span>
        </div>
      ) : now?.state === "ready" ? (
        <>
          <p className="grow">The replay is ready on {now.server}.</p>
          <Button tone="primary" icon={Play} busy={watch.isPending} onClick={() => watch.mutate()}>Watch in game</Button>
        </>
      ) : now?.state === "watching" ? <p>You are watching this replay on {now.server}.</p> : (
        <>
          <div className="grow">
            <p>Watch this minute in game, from any angle.</p>
            <p className="small muted">You have to be on a server of this network.</p>
          </div>
          <Button icon={Clapperboard} busy={prepare.isPending} onClick={() => prepare.mutate()}>Prepare replay</Button>
        </>
      )}
      {now?.state === "failed" ? <Note tone="critical">{now.message ?? "The replay could not be prepared."}</Note> : null}
    </div>
  );
}
