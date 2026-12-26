import { EllipsisVertical, KeyRound, Plus, Unplug } from "lucide-react";
import { useState } from "react";
import type { Server } from "../core/contract";
import { remove, send } from "../core/http";
import { useProof } from "../core/proof";
import { useAction, useCore } from "../core/query";
import { Ago, When } from "../core/time";
import { serverRole } from "../core/words";
import { useAsk } from "../kit/ask";
import { Button, CopyButton } from "../kit/button";
import { Page, Panel, Row, Table, Tag } from "../kit/data";
import { Field, Segments, TextInput } from "../kit/field";
import { Menu, MenuItem, Modal } from "../kit/overlay";
import { Empty, Loaded, Note } from "../kit/state";

interface Token { name: string; token: string }

export function Servers() {
  const query = useCore<Server[]>("/servers", { every: 10 });
  const { recent } = useProof();
  const ask = useAsk();
  const [adding, setAdding] = useState(false);
  const [token, setToken] = useState<Token | null>(null);
  const [shown, setShown] = useState(false);
  const show = (next: Token) => { setToken(next); setShown(true); };
  const rotate = useAction(async (name: string) => {
    await ask({ title: `New token for ${name}?`, body: "The old one stops working at once. The server is disconnected until its config has the new one.", action: "Make new token", danger: true });
    return recent(`Make a new token for ${name}`, () => send<Token>(`/servers/${encodeURIComponent(name)}/token`));
  }, { refresh: ["/servers", "/status"], then: show });
  const revoke = useAction(async (name: string) => {
    await ask({ title: `Revoke ${name}?`, body: "It can no longer connect. What it reported so far stays. A new token lets it back in.", action: "Revoke server", danger: true });
    return recent(`Revoke ${name}`, () => remove(`/servers/${encodeURIComponent(name)}`));
  }, { done: (_, name) => `${name} is revoked`, refresh: ["/servers", "/status", "/dashboard"] });
  return (
    <Page title="Servers" tab="Servers" about="Every Paper server and the proxy connect to Argos with a token of their own."
      actions={<Button tone="primary" icon={Plus} onClick={() => setAdding(true)}>Add server</Button>}>
      <Panel flush>
        <Loaded query={query} lines={6}>
          {(servers) => servers.length ? (
            <Table label="Servers" head={[
              { key: "name", label: "Name" }, { key: "state", label: "Connection" }, { key: "role", label: "Kind" }, { key: "runs", label: "Runs" }, { key: "plugin", label: "Argos" }, { key: "since", label: "Added", className: "num" }, { key: "more", label: "Actions", hidden: true },
            ]}>
              {servers.map((server) => (
                <Row key={server.name} data-off={server.revokedAt !== null || undefined}>
                  <td className="strong">{server.name}</td>
                  <td>{server.revokedAt ? <Tag tone="critical">Revoked</Tag> : <Connection connected={server.connected} lastSeen={server.lastSeen} />}</td>
                  <td className="soft">{serverRole(server.role)}</td>
                  <td className="soft">{server.platform ? `${server.platform} ${server.platformVersion ?? ""}` : <span className="muted">unknown</span>}{server.inGamePunishments ? <div className="small tone-high">Allows punishments in game</div> : null}</td>
                  <td className="soft">{server.pluginVersion ?? ""}</td>
                  <td className="num soft"><When at={server.createdAt} /></td>
                  <td className="num">
                    <Menu trigger={<button type="button" className="icon-btn" aria-label={`Actions for ${server.name}`}><EllipsisVertical size={17} aria-hidden /></button>}>
                      <MenuItem icon={KeyRound} onSelect={() => rotate.mutate(server.name)}>Make new token</MenuItem>
                      {server.revokedAt ? null : <MenuItem icon={Unplug} danger onSelect={() => revoke.mutate(server.name)}>Revoke</MenuItem>}
                    </Menu>
                  </td>
                </Row>
              ))}
            </Table>
          ) : <Empty title="No server yet" action={<Button icon={Plus} onClick={() => setAdding(true)}>Add server</Button>}>Add the proxy first, then every Paper server behind it.</Empty>}
        </Loaded>
      </Panel>
      <Add key={String(adding)} open={adding} onClose={() => setAdding(false)} onDone={(next) => { setAdding(false); show(next); }} />
      <Modal open={shown} onClose={() => setShown(false)} title={`Token for ${token?.name ?? ""}`} description="Shown only this once."
        footer={<Button tone="primary" onClick={() => setShown(false)}>I have saved it</Button>}>
        <div className="secret"><code className="grow break">{token?.token}</code><CopyButton small text={token?.token ?? ""} label="Copy token" /></div>
        <Note>Put it into the Argos config on {token?.name} as <code>core.token</code>, then restart the server. It shows up as connected here by itself.</Note>
      </Modal>
    </Page>
  );
}

export function Connection({ connected, lastSeen }: { connected: boolean; lastSeen: string | null }) {
  return connected ? <span className="mark"><span className="dot dot-good" aria-hidden />Connected</span>
    : <span className="mark"><span className="dot dot-off" aria-hidden /><span>{lastSeen ? <>Offline, seen <Ago at={lastSeen} /></> : "Never connected"}</span></span>;
}

function Add({ open, onClose, onDone }: { open: boolean; onClose: () => void; onDone: (token: Token) => void }) {
  const { recent } = useProof();
  const [name, setName] = useState("");
  const [role, setRole] = useState<Server["role"]>("AGENT");
  const [tried, setTried] = useState(false);
  const fine = /^[a-z0-9][a-z0-9_-]{0,31}$/.test(name);
  const add = useAction(() => recent(`Add the server ${name}`, () => send<Token>("/servers", { name, role })), { refresh: ["/servers", "/status", "/dashboard"], then: onDone });
  return (
    <Modal open={open} onClose={onClose} title="Add a server" onSubmit={() => { setTried(true); if (fine) { add.mutate(); } }}
      footer={<><Button onClick={onClose}>Cancel</Button><Button type="submit" tone="primary" busy={add.isPending}>Add server</Button></>}>
      <div className="stack gap-2">
        <span className="field-label">What is it?</span>
        <Segments<Server["role"]> label="Kind" value={role} onChange={setRole} options={[{ value: "AGENT", label: "Paper server" }, { value: "GATEWAY", label: "Proxy" }]} />
      </div>
      <Field label="Name" hint={role === "AGENT" ? "Exactly as it is called in the proxy's own settings, such as velocity.toml." : "For example proxy."} error={tried && !fine ? "1 to 32 lowercase letters, digits, - or _" : null}>
        <TextInput value={name} onChange={(next) => setName(next.toLowerCase())} maxLength={32} spellCheck={false} autoCapitalize="off" autoFocus />
      </Field>
    </Modal>
  );
}
