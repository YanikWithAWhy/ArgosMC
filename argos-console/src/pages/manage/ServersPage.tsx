import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Copy } from "lucide-react";
import { useState, type FormEvent } from "react";
import { del, get, post } from "../../api/client";
import type { Server } from "../../api/types";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Loading, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input, Select } from "../../ui/Field";

const SERVERS_KEY = ["servers"] as const;

/** The servers allowed to talk to the Core. A token is shown once; afterwards only its hash exists. */
export default function ServersPage() {
  const { can } = useSession();
  const client = useQueryClient();
  const guarded = useStepUp();
  const servers = useQuery({ queryKey: SERVERS_KEY, queryFn: () => get<Server[]>("/servers"), enabled: can("servers.manage"),
    refetchInterval: 30_000 });
  const [token, setToken] = useState<{ name: string; token: string } | null>(null);
  const [revoking, setRevoking] = useState<Server | null>(null);
  const rotate = useMutation({
    mutationFn: (name: string) => guarded(() => post<{ name: string; token: string }>(`/servers/${name}/token`)),
    onSuccess: (result) => {
      setToken(result);
      void client.invalidateQueries({ queryKey: SERVERS_KEY });
    },
  });

  if (!can("servers.manage")) {
    return <p className="text-ink-2">Your role does not manage servers.</p>;
  }
  return (
    <div className="flex flex-col gap-8">
      <div className="flex max-w-[64ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Servers</h2>
        <p className="text-ink-2">
          Every proxy and game server connects with its own token. Put the token into the server’s Argos config. It is
          shown only once.
        </p>
      </div>
      <AddServer onCreated={setToken} />
      {rotate.isError && !isStepUpCancelled(rotate.error) ? <ErrorNote error={rotate.error} /> : null}
      {servers.isPending ? <Loading /> : servers.isError ? <ErrorNote error={servers.error} /> : (
        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">Server</th>
                <th scope="col" className="py-2 pr-4 font-medium">Software</th>
                <th scope="col" className="py-2 pr-4 font-medium">Connection</th>
                <th scope="col" className="py-2 font-medium"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody>
              {servers.data.map((server) => (
                <tr key={server.name} className={`border-b border-line align-top ${server.revokedAt ? "text-ink-3" : ""}`}>
                  <td className="py-2.5 pr-4">
                    <span className="font-medium">{server.name}</span>
                    <span className="block text-[0.8125rem] text-ink-3">
                      {server.role === "GATEWAY" ? "Proxy" : "Game server"}
                      {server.inGamePunishments ? ", allows /punish in game" : ""}
                    </span>
                  </td>
                  <td className="dense py-2.5 pr-4 text-[0.875rem]">
                    {server.platform ? `${server.platform} ${server.platformVersion ?? ""}` : "never connected"}
                    {server.pluginVersion ? <span className="block text-ink-3">Argos {server.pluginVersion}</span> : null}
                  </td>
                  <td className="py-2.5 pr-4 text-[0.875rem]">
                    {server.revokedAt ? "Token revoked" : server.connected ? (
                      <span className="font-medium text-good">Connected</span>
                    ) : server.lastSeen ? <>Last seen <When at={server.lastSeen} /></> : "Waiting for first connection"}
                  </td>
                  <td className="py-2 text-right">
                    <span className="flex justify-end gap-1">
                      <Button size="sm" variant="quiet" onClick={() => rotate.mutate(server.name)}>
                        {server.revokedAt ? "New token" : "Replace token"}
                      </Button>
                      {server.revokedAt ? null : (
                        <Button size="sm" variant="quiet" onClick={() => setRevoking(server)}>Revoke</Button>
                      )}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <TokenDialog token={token} onClose={() => setToken(null)} />
      <RevokeDialog server={revoking} onClose={() => setRevoking(null)} />
    </div>
  );
}

function AddServer({ onCreated }: { onCreated: (token: { name: string; token: string }) => void }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [name, setName] = useState("");
  const [role, setRole] = useState<"AGENT" | "GATEWAY">("AGENT");
  const add = useMutation({
    mutationFn: () => guarded(() => post<{ name: string; token: string }>("/servers", { name, role })),
    onSuccess: (result) => {
      setName("");
      onCreated(result);
      void client.invalidateQueries({ queryKey: SERVERS_KEY });
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    add.mutate();
  }
  return (
    <form onSubmit={submit} className="flex flex-col gap-3">
      <h3>Add a server</h3>
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Name" className="min-w-48 flex-1">
          <Input name="server" autoComplete="off" spellCheck={false} value={name}
            onChange={(event) => setName(event.target.value.toLowerCase())} pattern="[a-z0-9][a-z0-9_\-]{0,31}" required />
        </Field>
        <Field label="Kind" className="w-48">
          <Select value={role} onChange={(event) => setRole(event.target.value as "AGENT" | "GATEWAY")}>
            <option value="AGENT">Game server</option>
            <option value="GATEWAY">Proxy</option>
          </Select>
        </Field>
        <Button type="submit" variant="primary" pending={add.isPending} >Add server</Button>
      </div>
      <p className="text-[0.8125rem] text-ink-3">
        For a game server, exactly its name in the proxy config, e.g. lobby from velocity.toml. Argos matches them by
        name: a game server may only act for players the proxy sees on it.
      </p>
      {add.isError && !isStepUpCancelled(add.error) ? <ErrorNote error={add.error} /> : null}
    </form>
  );
}

function TokenDialog({ token, onClose }: { token: { name: string; token: string } | null; onClose: () => void }) {
  const [copied, setCopied] = useState(false);
  return (
    <Dialog open={token !== null} onClose={() => {
      setCopied(false);
      onClose();
    }} title={`Token for ${token?.name ?? ""}`}
      description="Put it into the server’s Argos config now. It will not be shown again. A lost token can only be replaced.">
      <p className="select-all break-all rounded-md bg-surface-2 p-3 font-semibold">{token?.token}</p>
      <DialogActions>
        <span role="status" className="mr-auto self-center text-[0.8125rem] text-ink-2">{copied ? "Copied" : ""}</span>
        <Button icon={<Copy aria-hidden className="size-4" />} onClick={async () => {
          if (token) {
            await navigator.clipboard.writeText(token.token).then(() => setCopied(true), () => setCopied(false));
          }
        }}>Copy</Button>
        <Button variant="primary" onClick={onClose}>Done</Button>
      </DialogActions>
    </Dialog>
  );
}

function RevokeDialog({ server, onClose }: { server: Server | null; onClose: () => void }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const revoke = useMutation({
    mutationFn: () => guarded(() => del(`/servers/${server?.name}`)),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: SERVERS_KEY });
      onClose();
    },
  });
  return (
    <Dialog open={server !== null} onClose={onClose} title={`Revoke the token of ${server?.name ?? ""}?`}
      description="The server is disconnected at once and cannot connect again until it gets a new token. Its data stays.">
      {revoke.isError && !isStepUpCancelled(revoke.error) ? <ErrorNote error={revoke.error} /> : null}
      <DialogActions>
        <Button variant="quiet" onClick={onClose}>Cancel</Button>
        <Button variant="danger" pending={revoke.isPending} onClick={() => revoke.mutate()}>Revoke token</Button>
      </DialogActions>
    </Dialog>
  );
}
