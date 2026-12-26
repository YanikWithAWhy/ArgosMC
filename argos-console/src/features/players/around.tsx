import { useState } from "react";
import type { Surroundings } from "../../core/contract";
import { search } from "../../core/http";
import { useCore } from "../../core/query";
import { clockTime, moment } from "../../core/time";
import { personIn, plural, sentence } from "../../core/words";
import { Segments } from "../../kit/field";
import { Go, Named, PlayerLink } from "../../kit/marks";
import { Sheet } from "../../kit/overlay";
import { Empty, Loaded, Note } from "../../kit/state";
import { checkPage } from "../../shell/places";

const MINUTES = ["1", "2", "5", "15", "30"] as const;

/** What everyone on that server said and did around one moment. Looking at it is written to the audit log. */
export function Around({ place, player, onClose }: {
  place: { server: string; at: string } | null;
  player: { id: string; name: string };
  onClose: () => void;
}) {
  const [last, setLast] = useState(place);
  if (place && place !== last) {
    setLast(place);
  }
  const shown = place ?? last;
  return (
    <Sheet wide open={place !== null} onClose={onClose} title={shown ? `Around ${moment(shown.at)}` : ""}
      description={shown ? <>Everyone on {shown.server}. Looking here is kept in the <Go to={`/manage/audit${search({ player: player.name })}`}>audit log</Go>.</> : null}>
      {shown ? <Moment key={`${shown.server}-${shown.at}`} place={shown} player={player} /> : null}
    </Sheet>
  );
}

function Moment({ place, player }: { place: { server: string; at: string }; player: { id: string; name: string } }) {
  const [minutes, setMinutes] = useState<(typeof MINUTES)[number]>("5");
  const query = useCore<Surroundings>(`/context${search({ server: place.server, at: place.at, minutes, player: player.id })}`,
    { keep: true, fresh: 600 });
  return (
    <>
      <Segments label="Minutes before and after" value={minutes} onChange={setMinutes}
        options={MINUTES.map((value) => ({ value, label: `${value} min` }))} />
      <Loaded query={query} lines={8}>
        {(data) => (
          <div className="stack gap-5">
            <section className="stack gap-2">
              <h3>{plural(data.present.length, "player")} there</h3>
              <p className="line gap-3">{data.present.map((person) => <PlayerLink key={person.id} person={person} />)}</p>
            </section>
            {data.truncated ? <Note tone="high">There was too much to show all of it. Pick fewer minutes to see everything.</Note> : null}
            {data.entries.length ? (
              <ol className="events">
                {data.entries.map((entry, index) => (
                  <li key={index} className="event" data-own={entry.player?.id === player.id || undefined}
                    data-moment={entry.at === place.at || undefined}>
                    <time dateTime={entry.at} className="event-time">{clockTime(entry.at)}</time>
                    <span className="break">{entry.player ? <PlayerLink person={entry.player} /> : null} <Said entry={entry} /></span>
                  </li>
                ))}
              </ol>
            ) : <Empty title="Nobody said or did anything">Pick more minutes to look further.</Empty>}
          </div>
        )}
      </Loaded>
    </>
  );
}

/** What someone said or did. A player or an anticheat check named in it leads there. */
function Said({ entry: { kind, title, detail, data } }: { entry: Surroundings["entries"][number] }) {
  if (kind === "chat") {
    return detail;
  }
  if (kind === "command") {
    return <code>{detail}</code>;
  }
  const words = title ?? sentence(kind);
  // The Core writes these as "grim Reach ×60".
  const check = kind === "flag" ? words.replace(/ ×\d+$/, "") : null;
  return (
    <span className="soft">
      {check ? <><Go to={checkPage(check)}>{check}</Go>{words.slice(check.length)}</> : <Named text={words} person={personIn(data.player ?? data.other)} />}
      {detail ? `, ${detail}` : null}
    </span>
  );
}
