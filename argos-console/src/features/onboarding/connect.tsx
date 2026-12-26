import { KeyRound, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import type { PortalServers, Server } from "../../core/contract";
import { explain, send } from "../../core/http";
import { portalClosed, useAction, useCore } from "../../core/query";
import { Ago } from "../../core/time";
import { Button, CopyButton, IconButton } from "../../kit/button";
import { Panel } from "../../kit/data";
import { Field, Segments, TextInput } from "../../kit/field";
import { AnimatePresence, Reveal, m, settle } from "../../kit/motion";
import { Loaded, Note } from "../../kit/state";
import { StepHead } from "./guide";

interface Token { name: string; token: string }

/** Tokens the Core gave out on this visit, by server. It shows each only once, so they live as long as the page. */
export type Tokens = Record<string, string>;

const REFRESH = ["/onboarding/servers"];
const KIND: Record<Server["role"], string> = { GATEWAY: "Proxy", AGENT: "Minecraft server" };

export function ConnectServers({ tokens, keep, next }: { tokens: Tokens; keep: (token: Token) => void; next: () => void }) {
  const query = useCore<PortalServers>("/onboarding/servers", { every: 3 });
  // Only one server explains itself at a time: first the one added last.
  const [explained, setExplained] = useState<string | null>(() => Object.keys(tokens).at(-1) ?? null);
  const added = (token: Token) => { keep(token); setExplained(token.name); };
  const connected = query.data?.servers.filter((server) => server.connected).length ?? 0;
  return (
    <div className="stack gap-5">
      <StepHead title="Connect your servers">
        Argos sees your network through a plugin on the proxy and on every Minecraft server behind it. Add them here, starting with the proxy.
      </StepHead>
      <Loaded query={query} lines={4}>
        {({ address, servers }) => (
          <div className="stack gap-4">
            <AddressNote address={address} />
            {servers.length ? (
              <Panel flush>
                <ul className="entries">
                  <AnimatePresence initial={false}>
                    {servers.map((server) => (
                      <m.li key={server.name} layout="position" initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }} transition={settle} className="entry">
                        <Entry server={server} address={address} token={tokens[server.name]} keep={added}
                          open={explained === server.name} onOpen={(open) => setExplained(open ? server.name : null)} />
                      </m.li>
                    ))}
                  </AnimatePresence>
                </ul>
              </Panel>
            ) : null}
            <Add key={servers.length} servers={servers} first={!connected} keep={added} />
          </div>
        )}
      </Loaded>
      <p className="sr-only" role="status">{query.data ? `${connected} of ${query.data.servers.length} servers connected` : ""}</p>
      <div className="line gap-3 guide-actions">
        <Button tone={connected ? "primary" : "plain"} onClick={next}>Continue</Button>
        {query.data && !connected ? <span className="muted">You can go on, but Argos sees nobody join before a server is connected.</span> : null}
      </div>
    </div>
  );
}

/** Says so when the plugins could not reach the address the Core gives out. */
function AddressNote({ address }: { address: string }) {
  const { protocol, hostname } = new URL(address);
  const local = ["localhost", "127.0.0.1", "[::1]"].includes(hostname);
  if (hostname !== window.location.hostname) {
    return (
      <Note tone="high">
        The Core believes its address is <code>{hostname}</code>, but you opened it as <code>{window.location.hostname}</code>. Set <code>ARGOS_PUBLIC_URL</code> to
        the address your staff will use and restart the Core, or your servers get the wrong one.
      </Note>
    );
  }
  return protocol === "ws:" && !local ? (
    <Note tone="high">
      This address is not encrypted, and the plugins only accept that on the same machine. Put HTTPS in front of the Core and set <code>ARGOS_PUBLIC_URL</code> to it.
    </Note>
  ) : null;
}

function Entry({ server, address, token, keep, open, onOpen }: {
  server: Server;
  address: string;
  token?: string;
  keep: (token: Token) => void;
  open: boolean;
  onOpen: (open: boolean) => void;
}) {
  const { name, connected, lastSeen } = server;
  const renew = useAction(() => send<Token>("/onboarding/servers/token", { name }), { refresh: REFRESH, then: keep, failed: portalClosed });
  const remove = useAction(() => send("/onboarding/servers/remove", { name }), { done: `${name} is removed`, refresh: REFRESH, failed: portalClosed });
  const fresh = !connected && lastSeen === null;
  return (
    <div className="stack gap-3 grow">
      <div className="line">
        <span className="install-name">
          <span className="strong" translate="no">{name}</span>
          <span className="muted install-kind">{KIND[server.role]}</span>
        </span>
        <span className="mark">
          <span className={`dot ${connected ? "dot-good" : fresh ? "dot-waiting" : "dot-off"}`} aria-hidden />
          {connected ? <>Connected{server.platform ? <span className="muted wide-only">{server.platform}</span> : null}</> : fresh ? "Waiting for it to connect" : <>Offline, seen <Ago at={lastSeen!} /></>}
        </span>
        {fresh ? (
          <span className="row gap-1">
            {token ? <Button small tone="quiet" aria-expanded={open} aria-label={`How to connect ${name}`} onClick={() => onOpen(!open)}>{open ? "Hide" : "How to connect"}</Button>
              : <Button small tone="quiet" icon={KeyRound} busy={renew.isPending} onClick={() => renew.mutate()}>New token</Button>}
            <IconButton label={`Remove ${name}`} icon={Trash2} busy={remove.isPending} onClick={() => remove.mutate()} />
          </span>
        ) : null}
      </div>
      <Reveal show={fresh && open && token !== undefined}><Install role={server.role} address={address} token={token ?? ""} /></Reveal>
    </div>
  );
}

function Install({ role, address, token }: { role: Server["role"]; address: string; token: string }) {
  const proxy = role === "GATEWAY";
  const lines = proxy ? `core.url=${address}\ncore.token=${token}` : `core:\n  url: "${address}"\n  token: "${token}"`;
  return (
    <ol className="install">
      <li>
        Put {proxy ? <><code>Argos-Velocity.jar</code> or <code>Argos-BungeeCord.jar</code></> : <code>Argos-Agent.jar</code>} into its <code>plugins</code> folder and start it once.
      </li>
      <li className="stack gap-2">
        <span>Change these lines in <code>{proxy ? "plugins/argos/config.properties" : "plugins/Argos/config.yml"}</code>. {proxy ? <> On BungeeCord the folder is <code>plugins/Argos</code>.</> : null} The token is only shown until you leave this page.</span>
        <span className="secret install-lines"><pre className="grow">{lines}</pre><CopyButton small text={lines} label="Copy lines" /></span>
        {proxy ? null : <span className="muted">Without a proxy in front of this server, also set <code>standalone: true</code> there.</span>}
      </li>
      <li>Restart it. It shows up as connected here by itself.</li>
    </ol>
  );
}

/** @param first whether adding is still what matters most on this page */
function Add({ servers, first, keep }: { servers: Server[]; first: boolean; keep: (token: Token) => void }) {
  const proxies = servers.some((server) => server.role === "GATEWAY");
  const [role, setRole] = useState<Server["role"]>(proxies ? "AGENT" : "GATEWAY");
  const [name, setName] = useState(proxies || servers.length ? "" : "proxy");
  const [problem, setProblem] = useState<string | null>(null);
  const add = useAction(() => send<Token>("/onboarding/servers", { name, role }), {
    refresh: REFRESH, then: keep, failed: (error) => { portalClosed(error); setProblem(explain(error)); return true; },
  });
  const pick = (next: Server["role"]) => {
    setRole(next);
    setProblem(null);
    setName((now) => (next === "GATEWAY" && !now ? "proxy" : next === "AGENT" && now === "proxy" ? "" : now));
  };
  return (
    <Panel title={servers.length ? "Add another" : "Add the first one"}>
      <form className="stack gap-4" noValidate onSubmit={(event) => {
        event.preventDefault();
        const fine = /^[a-z0-9][a-z0-9_-]{0,31}$/.test(name);
        setProblem(fine ? null : "1 to 32 lowercase letters, digits, - or _");
        if (fine) {
          add.mutate();
        }
      }}>
        <div><Segments<Server["role"]> label="What is it?" value={role} onChange={pick} options={[{ value: "GATEWAY", label: KIND.GATEWAY }, { value: "AGENT", label: KIND.AGENT }]} /></div>
        <Field label="Name" hint={role === "AGENT" ? "Exactly as the proxy calls it, for example in velocity.toml. Without a proxy, any name will do." : "Any name, for example proxy."} error={problem}>
          <TextInput value={name} onChange={(next) => setName(next.toLowerCase())} maxLength={32} spellCheck={false} autoCapitalize="off" autoComplete="off" />
        </Field>
        <div><Button type="submit" tone={first ? "primary" : "plain"} icon={Plus} busy={add.isPending}>{role === "AGENT" ? "Add server" : "Add proxy"}</Button></div>
      </form>
    </Panel>
  );
}
