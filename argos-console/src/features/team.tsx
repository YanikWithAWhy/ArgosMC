import { Check, Crown, EllipsisVertical, LockKeyhole, LockKeyholeOpen, RotateCcw, UserMinus, UserPlus, X } from "lucide-react";
import { useState } from "react";
import type { Role, Roles, StaffRow } from "../core/contract";
import { change, remove, send } from "../core/http";
import { useProof } from "../core/proof";
import { useAction, useCore } from "../core/query";
import { useSession } from "../core/session";
import { Ago, moment } from "../core/time";
import { useAsk } from "../kit/ask";
import { Button, Tip } from "../kit/button";
import { Page, Panel, Row, Table, Tag } from "../kit/data";
import { Choice, Field, TextInput } from "../kit/field";
import { Go, Online, PlayerLink } from "../kit/marks";
import { AnimatePresence, m, settle } from "../kit/motion";
import { Menu, MenuItem, MenuLine, Modal } from "../kit/overlay";
import { Empty, Loaded, Note } from "../kit/state";

const REFRESH = ["/staff", "/roles", "/dashboard"];

export function Team() {
  const staff = useCore<StaffRow[]>("/staff", { every: 5 });
  const roles = useCore<Roles>("/roles");
  const [adding, setAdding] = useState(false);
  const nodes = roles.data?.source === "NODES";
  return (
    <Page title="Team" tab="Team" about="Who works here, with which role, and who may sign in to the Console."
      actions={roles.data ? <Button tone={nodes ? undefined : "primary"} icon={UserPlus} onClick={() => setAdding(true)}>{nodes ? "Add Manager" : "Add person"}</Button> : null}>
      <Loaded query={staff} lines={8}>
        {(rows) => {
          const waiting = rows.filter((row) => row.request?.status === "PENDING" || row.account?.status === "PENDING");
          return (
            <div className="stack gap-4">
              {waiting.length ? <Requests rows={waiting} /> : null}
              {nodes ? <Note>Roles come from the permissions plugin in game. Give someone the node of a role there, and they ask for it here when they join. Only Manager is given and taken here.</Note> : null}
              <Panel flush>
                {rows.length ? (
                  <Table label="Team" head={[{ key: "name", label: "Name" }, { key: "role", label: "Role" }, { key: "account", label: "Console access" }, { key: "login", label: "Last login", className: "num" }, { key: "more", label: "Actions", hidden: true }]}>
                    {rows.map((row) => <Person key={row.id} row={row} roles={roles.data} />)}
                  </Table>
                ) : <Empty title="Nobody is on the team yet" />}
              </Panel>
            </div>
          );
        }}
      </Loaded>
      <Add key={String(adding)} open={adding} roles={roles.data} onClose={() => setAdding(false)} />
    </Page>
  );
}

/** What waits for a yes or no comes first and leaves the list when it is answered. */
function Requests({ rows }: { rows: StaffRow[] }) {
  const { always } = useProof();
  const ask = useAsk();
  const answer = useAction(async ({ row, yes }: { row: StaffRow; yes: boolean }) => {
    const base = `/staff/${row.id}`;
    if (row.request?.status === "PENDING") {
      return always(`${yes ? "Give" : "Refuse"} ${row.name} the role ${row.request.role}`, (proof) => send(`${base}/role-request/${yes ? "approve" : "decline"}`, undefined, proof));
    }
    if (yes) {
      return always(`Let ${row.name} into the Console`, (proof) => send(`${base}/approve`, undefined, proof));
    }
    const reason = await ask({ title: `Refuse ${row.name}?`, body: "Their account is locked. You can unlock it later.", action: "Refuse access", danger: true, reason: { label: "Why?", required: true, max: 300 } });
    return always(`Refuse ${row.name}`, (proof) => send(`${base}/lock`, { reason }, proof));
  }, { done: (_, { row, yes }) => `${row.name} ${yes ? "accepted" : "refused"}`, refresh: REFRESH });
  return (
    <Panel title="Waiting for you" flush>
      <ul className="entries">
        <AnimatePresence initial={false}>
          {rows.map((row) => {
            const { request } = row;
            return (
              <m.li key={row.id} layout="position" exit={{ opacity: 0, x: 24 }} transition={settle} className="entry">
                <div className="grow">
                  <p><PlayerLink person={row} /> {request?.status === "PENDING" ? <>got the role <RoleLink id={request.roleId} name={request.role} /> in game</> : <>set up a Console account{row.role ? <> as <RoleLink {...row.role} /></> : ""}</>}</p>
                  <p className="small muted">{request?.status === "PENDING" ? <><Ago at={request.requestedAt} />{request.server ? ` on ${request.server}` : ""}</> : row.account ? <Ago at={row.account.createdAt} /> : null}. Only accept people you expect.</p>
                </div>
                <div className="row">
                  <Button small tone="primary" icon={Check} busy={answer.isPending && answer.variables.row.id === row.id && answer.variables.yes} disabled={answer.isPending} onClick={() => answer.mutate({ row, yes: true })}>Accept</Button>
                  <Button small icon={X} disabled={answer.isPending} onClick={() => answer.mutate({ row, yes: false })}>Refuse</Button>
                </div>
              </m.li>
            );
          })}
        </AnimatePresence>
      </ul>
    </Panel>
  );
}

function Person({ row, roles }: { row: StaffRow; roles: Roles | undefined }) {
  const { me } = useSession();
  const { always } = useProof();
  const ask = useAsk();
  const base = `/staff/${row.id}`;
  const own = row.id === me.id;
  const nodes = roles?.source === "NODES";
  const setRole = useAction(async (role: Role) => {
    if (role.owner) {
      await ask({ title: `Make ${row.name} ${role.name}?`, body: "They can do everything you can, and take this role from you too. Only another Manager can take it back.", action: `Make ${role.name}` });
    }
    return always(`Make ${row.name} ${role.name}`, (proof) => change(`${base}/role`, { roleId: role.id }, proof));
  }, { done: (_, role) => `${row.name} is ${role.name} now`, refresh: REFRESH });
  const dropRole = useAction(async () => {
    await ask({
      title: `Take the role of ${row.name}?`, action: "Take role", danger: true,
      body: nodes ? "They stop being Manager and lose the Console at once. If their permissions in game give them a role, it then waits here for your approval."
        : "They leave the team and lose the Console at once.",
    });
    return always(`Take the role of ${row.name}`, (proof) => remove(`${base}/role`, proof));
  }, { done: nodes ? `${row.name} is not Manager any more` : `${row.name} left the team`, refresh: REFRESH });
  const lock = useAction(async () => {
    const reason = await ask({ title: `Lock ${row.name} out of the Console?`, body: "They are signed out everywhere and cannot sign in until you unlock them.", action: "Lock account", danger: true, reason: { label: "Why?", required: true, max: 300 } });
    return always(`Lock ${row.name}`, (proof) => send(`${base}/lock`, { reason }, proof));
  }, { done: `${row.name} is locked out`, refresh: REFRESH });
  const unlock = useAction(() => always(`Unlock ${row.name}`, (proof) => send(`${base}/unlock`, undefined, proof)), { done: `${row.name} can sign in again`, refresh: REFRESH });
  const reset = useAction(async () => {
    await ask({ title: `Reset the login of ${row.name}?`, body: "For a lost phone and lost backup codes. Password, authenticator and passkeys are deleted, and they set up their account again with a link they get in game.", action: "Reset login", danger: true });
    return always(`Reset the login of ${row.name}`, (proof) => send(`${base}/reset`, undefined, proof));
  }, { done: `${row.name} has to set up the login again`, refresh: REFRESH });
  const mine = me.owner ? 0 : me.rank;
  const manageable = !own && (me.owner || row.role === null || row.role.rank > mine);
  const choices = roles?.roles.filter(({ owner, rank }) => me.owner ? true : !owner && rank > mine) ?? [];
  const free = roles?.source === "CONSOLE" && manageable;
  // Manager is given and taken here even while every other role comes from permission nodes.
  const manager = nodes && !row.role?.owner ? roles?.roles.find(({ owner }) => owner) : undefined;
  const droppable = row.role !== null && (free || (nodes && row.role.owner));
  return (
    <Row>
      <td><span className="row"><PlayerLink person={row} /><Online online={row.online} />{own ? <span className="muted small">you</span> : null}</span></td>
      <td>
        {free && choices.length ? (
          <Choice label={`Role of ${row.name}`} value={row.role ? String(row.role.id) : null} placeholder="No role" disabled={setRole.isPending}
            onChange={(id) => { const role = choices.find((one) => String(one.id) === id); if (role && role.id !== row.role?.id) { setRole.mutate(role); } }}
            options={choices.map(({ id, name }) => ({ value: String(id), label: name }))} />
        ) : row.role ? <RoleLink {...row.role} /> : <span className="muted">No role</span>}
        {row.request?.status === "DECLINED" ? <div className="small muted">Asked for <RoleLink id={row.request.roleId} name={row.request.role} />, refused</div> : null}
      </td>
      <td><Access row={row} /></td>
      <td className="num soft">{row.account?.lastLoginAt ? <Ago at={row.account.lastLoginAt} /> : row.account ? "never" : ""}</td>
      <td className="num">
        {manageable && (row.account || row.role || manager) ? (
          <Menu trigger={<button type="button" className="icon-btn" aria-label={`Actions for ${row.name}`}><EllipsisVertical size={17} aria-hidden /></button>}>
            {row.account?.status === "LOCKED" ? <MenuItem icon={LockKeyholeOpen} onSelect={() => unlock.mutate()}>Unlock account</MenuItem> : null}
            {row.account && row.account.status !== "LOCKED" ? <MenuItem icon={LockKeyhole} onSelect={() => lock.mutate()}>Lock account</MenuItem> : null}
            {row.account ? <MenuItem icon={RotateCcw} onSelect={() => reset.mutate()}>Reset login</MenuItem> : null}
            {row.account && (manager || droppable) ? <MenuLine /> : null}
            {manager ? <MenuItem icon={Crown} onSelect={() => setRole.mutate(manager)}>Make {manager.name}</MenuItem> : null}
            {droppable ? <MenuItem icon={UserMinus} danger onSelect={() => dropRole.mutate()}>Take role</MenuItem> : null}
          </Menu>
        ) : null}
      </td>
    </Row>
  );
}

const RoleLink = ({ id, name }: { id: number; name: string }) => <Go to={`/manage/roles/${id}`} className="who">{name}</Go>;

function Access({ row }: { row: StaffRow }) {
  const { account } = row;
  if (!account) {
    return <span className="muted">Not set up</span>;
  }
  const since = account.approvedAt ? `Approved ${moment(account.approvedAt)}` : `Set up ${moment(account.createdAt)}`;
  return (
    <span className="line gap-1">
      <Tip text={since}><span>{account.status === "ACTIVE" ? <Tag tone="good">Active</Tag> : account.status === "PENDING" ? <Tag tone="high">Waits for approval</Tag> : <Tag tone="critical">Locked</Tag>}</span></Tip>
      {row.confirmed ? null : <Tip text="The Console lets them in as soon as they join the network with their role."><span><Tag tone="high">Not confirmed in game</Tag></span></Tip>}
      {account.status === "LOCKED" && account.statusReason ? <span className="small muted">{account.statusReason}</span> : null}
    </span>
  );
}

function Add({ open, roles, onClose }: { open: boolean; roles: Roles | undefined; onClose: () => void }) {
  const { me } = useSession();
  const { always } = useProof();
  const [name, setName] = useState("");
  const [chosen, setChosen] = useState<string | null>(null);
  const [tried, setTried] = useState(false);
  const choices = roles?.roles.filter(({ owner, rank }) => me.owner || (!owner && rank > me.rank)) ?? [];
  // The only role given here while the others come from permission nodes.
  const manager = roles?.source === "NODES" ? roles.roles.find(({ owner }) => owner) : undefined;
  const role = manager ? String(manager.id) : chosen;
  const who = name.trim();
  const add = useAction(() => always(manager ? `Make ${who} ${manager.name}` : `Add ${who} to the team`, (proof) => send("/staff", { name: who, roleId: Number(role) }, proof)), {
    done: manager ? `${who} is ${manager.name} now` : `${who} is on the team`, refresh: REFRESH, then: onClose,
  });
  return (
    <Modal open={open} onClose={onClose} title={manager ? `Add a ${manager.name}` : "Add a person"}
      description={`${manager ? "They can do everything you can, and take this role from you too. " : ""}They set up their Console account themselves, with a link they get by typing /console setup in game.`}
      onSubmit={() => { setTried(true); if (who && role) { add.mutate(); } }}
      footer={<><Button onClick={onClose}>Cancel</Button><Button type="submit" tone="primary" busy={add.isPending}>{manager ? `Add ${manager.name}` : "Add person"}</Button></>}>
      <Field label="Minecraft name" hint="They must have joined the network once." error={tried && !who ? "Enter the name" : null}><TextInput value={name} onChange={setName} maxLength={32} spellCheck={false} autoFocus /></Field>
      {manager ? null : <Field label="Role" error={tried && !role ? "Choose a role" : null}><Choice value={role} onChange={setChosen} options={choices.map(({ id, name: label }) => ({ value: String(id), label }))} /></Field>}
    </Modal>
  );
}

