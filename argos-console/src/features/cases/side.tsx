import { useState } from "react";
import { Link } from "react-router";
import type { CaseRow, Factor, PlayerProfile } from "../../core/contract";
import { useCore } from "../../core/query";
import { Ago, span } from "../../core/time";
import { FACTOR, clientName, platformName, plural, sentence } from "../../core/words";
import { Button } from "../../kit/button";
import { Fact, Facts, Panel } from "../../kit/data";
import { Go, Mods } from "../../kit/marks";
import { Count, Reveal, m } from "../../kit/motion";
import { Loaded } from "../../kit/state";

/** How many of something a player has on record. If there are any, it leads to them. */
export function OnRecord({ player, view, count, one }: { player: string; view: "cases" | "punishments"; count: number; one: string }) {
  const words = plural(count, one);
  return count ? <Go to={`/players/${player}?view=${view}`}>{words}</Go> : words;
}

export function PlayerFacts({ player }: { player: PlayerProfile }) {
  return (
    <Panel title="Player" actions={<Link to={`/players/${player.id}`} className="btn btn-plain btn-small">Open</Link>}>
      <Facts>
        <Fact label="Now">{player.online ? `Online${player.server ? ` on ${player.server}` : ""}` : <>Last seen <Ago at={player.lastSeen} /></>}</Fact>
        <Fact label="Playtime">{span(player.playtimeSeconds)}</Fact>
        <Fact label="First seen"><Ago at={player.firstSeen} /></Fact>
        <Fact label="Plays on">{platformName(player.platform)}{player.client?.brand ? `, ${clientName(player.client.brand)}` : ""} <Mods brand={player.client?.brand} /></Fact>
        <Fact label="On record"><OnRecord player={player.id} view="cases" count={player.counts.cases} one="case" />, <OnRecord player={player.id} view="punishments" count={player.counts.punishments} one="punishment" /></Fact>
        <Fact label="Reports">{player.counts.reportsAgainst} against, {player.counts.reportsFiled} by them</Fact>
        {player.staffRole ? <Fact label="Staff"><span className="tone-high strong">{player.staffRole}</span></Fact> : null}
      </Facts>
    </Panel>
  );
}

/** The score, and on request what it is made of; that request is logged, so it is never made by itself. */
export function ScoreFacts({ row, mayExplain, path = `/cases/${row.id}/breakdown` }: {
  row: Pick<CaseRow, "id" | "score" | "risk" | "urgency">;
  mayExplain: boolean;
  path?: string;
}) {
  const [asked, setAsked] = useState(false);
  const factors = useCore<Factor[]>(path, { enabled: asked, fresh: 60 });
  return (
    <Panel title="Score" actions={mayExplain && !asked ? <Button small onClick={() => setAsked(true)}>Why this score?</Button> : null}>
      <div className="score-figure">
        <span className="figure-value"><Count value={row.score} /></span>
        <div className="grow stack gap-2">
          <Half label="Risk" value={row.risk} />
          <Half label="Urgency" value={row.urgency} />
        </div>
      </div>
      <Reveal show={asked}>
        <div className="score-why">
          <Loaded query={factors} lines={4} compact>
            {(list) => list.length ? (
              <ul className="stack gap-2">
                {list.map((factor) => (
                  <li key={factor.key} className="factor">
                    <span className="strong num">{factor.points > 0 ? `+${factor.points}` : factor.points}</span>
                    <span>{FACTOR[factor.key] ?? sentence(factor.key)}{factor.detail ? <span className="muted">, {factor.detail}</span> : null}{factor.urgency ? <span className="muted"> (urgency)</span> : null}</span>
                  </li>
                ))}
              </ul>
            ) : <p className="muted">Nothing adds to the score right now.</p>}
          </Loaded>
        </div>
      </Reveal>
    </Panel>
  );
}

function Half({ label, value }: { label: string; value: number }) {
  return (
    <div className="half">
      <span className="muted">{label}</span>
      <span className="half-bar" aria-hidden><m.span initial={{ scaleX: 0 }} animate={{ scaleX: Math.min(1, value / 100) }} transition={{ duration: 0.5, ease: [0.2, 0.8, 0.2, 1] }} /></span>
      <span className="num">{value}</span>
    </div>
  );
}
