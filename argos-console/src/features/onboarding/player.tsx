import { RefreshCw } from "lucide-react";
import { useState } from "react";
import type { Candidate, NewManager, Person, Portal, PortalServers } from "../../core/contract";
import { search, send } from "../../core/http";
import { keyOf, portalClosed, queries, useAction, useCore } from "../../core/query";
import { Ago } from "../../core/time";
import { Button } from "../../kit/button";
import { Panel } from "../../kit/data";
import { SearchInput } from "../../kit/field";
import { AnimatePresence, m, settle } from "../../kit/motion";
import { Loaded } from "../../kit/state";
import { notify } from "../../kit/toast";
import { StepHead } from "./guide";

/** From this many players on, there is a search above them. */
const MANY = 8;

export function ChoosePlayer({ chosen, back, next }: { chosen: Person | null; back: () => void; next: () => void }) {
  const [text, setText] = useState("");
  const [picked, setPicked] = useState<Person | null>(chosen);
  const query = useCore<Candidate[]>(`/onboarding/players${search({ q: text.trim() })}`, { every: 3, keep: true });
  const choose = useAction((id: string) => send<NewManager>("/onboarding/choose", { id }), {
    failed: portalClosed,
    then: (player) => {
      queries.setQueryData<Portal>(keyOf("/onboarding"), (portal) => portal?.visit ? { ...portal, visit: { ...portal.visit, player } } : portal);
      next();
    },
  });
  return (
    <div className="stack gap-5">
      <StepHead title="Which player are you?">
        The player you choose becomes Manager and may do everything in Argos. Everyone else gets a role from you later.
      </StepHead>
      <Loaded query={query} lines={5}>
        {(players) => players.length || text ? (
          <div className="stack gap-3">
            <div className="row gap-3">
              <div className="grow">
                {players.length > MANY || text ? <SearchInput label="Find a player" value={text} onChange={setText} />
                  : <p className="soft">Players show up here as they join.</p>}
              </div>
              <Refresh ask={() => [query.refetch()]} />
            </div>
            {players.length ? (
              <Panel flush>
                <div role="radiogroup" aria-label="Players" className="candidates">
                  <AnimatePresence initial={false}>
                    {players.map((player) => (
                      <m.div key={player.id} layout="position" initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }} transition={settle}>
                        <label className="candidate" data-on={player.id === picked?.id || undefined} data-off={player.hasAccount || undefined}>
                          <input type="radio" name="player" className="candidate-dot" checked={player.id === picked?.id} disabled={player.hasAccount} onChange={() => setPicked(player)} />
                          <span className="strong cut grow" translate="no">{player.name}</span>
                          <Whereabouts player={player} />
                        </label>
                      </m.div>
                    ))}
                  </AnimatePresence>
                </div>
              </Panel>
            ) : <p className="muted">Nobody whose name starts with “{text}” has joined yet.</p>}
          </div>
        ) : <Nobody back={back} players={query.refetch} />}
      </Loaded>
      <div className="line guide-actions">
        <Button tone="primary" disabled={!picked} busy={choose.isPending} onClick={() => picked && choose.mutate(picked.id)}>{picked ? `Continue as ${picked.name}` : "Continue"}</Button>
        <Button tone="quiet" onClick={back}>Back</Button>
      </div>
    </div>
  );
}

/** The list asks by itself every few seconds. This is for whoever does not want to wait, and shows that it did ask. */
function Refresh({ ask }: { ask: () => Promise<{ error: Error | null }>[] }) {
  const [state, setState] = useState<"busy" | "done" | null>(null);
  const refresh = async () => {
    setState("busy");
    // An answer comes within a few milliseconds, too fast to see that anything happened.
    const [answers] = await Promise.all([Promise.all(ask()), new Promise((done) => window.setTimeout(done, 500))]);
    const error = answers.find((answer) => answer.error)?.error;
    if (error && !portalClosed(error)) {
      notify.failed(error);
    }
    setState(error ? null : "done");
  };
  return (
    <>
      <Button icon={RefreshCw} busy={state === "busy"} onClick={() => void refresh()}>Refresh</Button>
      <span className="sr-only" role="status">{state === "done" ? "The list is up to date" : ""}</span>
    </>
  );
}

function Whereabouts({ player }: { player: Candidate }) {
  if (player.hasAccount) {
    return <span className="small">Has an account already</span>;
  }
  return player.online
    ? <span className="mark"><span className="dot dot-good" aria-hidden />{player.server ? `Online on ${player.server}` : "Online"}</span>
    : <span className="muted">Seen <Ago at={player.lastSeen} /></span>;
}

/** The list fills by itself as soon as someone joins, so this only says what to do for that. */
function Nobody({ back, players }: { back: () => void; players: () => Promise<{ error: Error | null }> }) {
  const servers = useCore<PortalServers>("/onboarding/servers", { every: 3 });
  const seeing = servers.data?.servers.some((server) => server.connected);
  return (
    <Panel>
      <div className="stack gap-3">
        <div className="stack gap-2" role="status">
          <p className="mark strong"><span className={`dot ${seeing ? "dot-waiting" : "dot-off"}`} aria-hidden />{seeing ? "Waiting for you to join" : "No server is connected yet"}</p>
          <p className="soft">{seeing
            ? "Join your network in Minecraft. You show up here within a few seconds."
            : "Argos only knows players it has seen join. Connect your proxy or your server first, then join it."}</p>
        </div>
        <div className="line">
          <Refresh ask={() => [players(), servers.refetch()]} />
          {servers.data && !seeing ? <Button onClick={back}>Back to the servers</Button> : null}
        </div>
      </div>
    </Panel>
  );
}
