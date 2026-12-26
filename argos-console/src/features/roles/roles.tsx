import { ArrowDown, ArrowUp, ChevronRight, Plus } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import type { Role, Roles, RoleSource, SourcePreview } from "../../core/contract";
import { change, read } from "../../core/http";
import { useProof } from "../../core/proof";
import { useAction, useCore } from "../../core/query";
import { plural } from "../../core/words";
import { useAsk } from "../../kit/ask";
import { Button, ButtonLink, IconButton } from "../../kit/button";
import { Page, Panel, Tag } from "../../kit/data";
import { Segments, Toggle } from "../../kit/field";
import { Go } from "../../kit/marks";
import { Reveal, m, settle } from "../../kit/motion";
import { Loaded } from "../../kit/state";
import { StarNote } from "./star";

const TEAM = <Go to="/manage/staff">Team page</Go>;

export function RolesPage() {
  const query = useCore<Roles>("/roles");
  return (
    <Page title="Roles" tab="Roles" about="What each role may do. Higher roles come first; several rules depend on who stands above whom."
      actions={<ButtonLink tone="primary" icon={Plus} to="/manage/roles/new">Add role</ButtonLink>}>
      <Loaded query={query} lines={8}>
        {(data) => (
          <div className="columns">
            <Ranking key={data.roles.map(({ id }) => id).join()} roles={data.roles} />
            <Origin data={data} />
          </div>
        )}
      </Loaded>
    </Page>
  );
}

/** The order is changed here first and sent as a whole, because every change of it needs a code. */
function Ranking({ roles }: { roles: Role[] }) {
  const { always } = useProof();
  const owner = roles.filter((role) => role.owner);
  const [order, setOrder] = useState(() => roles.filter((role) => !role.owner));
  const changed = order.some(({ id }, index) => id !== roles.filter((role) => !role.owner)[index]?.id);
  const save = useAction(() => always("Change the order of the roles", (proof) => change("/roles/order", { ids: order.map(({ id }) => id) }, proof)), { done: "Order saved", refresh: ["/roles", "/staff"] });
  const shift = (index: number, by: number) => {
    const next = [...order];
    const [moved] = next.splice(index, 1);
    next.splice(index + by, 0, moved!);
    setOrder(next);
  };
  return (
    <Panel flush title="Highest first">
      <ol className="entries">
        {[...owner, ...order].map((role) => {
          const index = order.indexOf(role);
          return (
            <m.li key={role.id} layout="position" transition={settle} className="entry entry-link">
              <Link to={`/manage/roles/${role.id}`} className="entry-main">
                <span className="grow">
                  <span className="line"><span className="strong">{role.name}</span>{role.secondApproval ? <Tag>Permanent bans need approval</Tag> : null}</span>
                  <span className="small muted pick-detail">{plural(role.members, "member")}, {role.owner ? "may do everything" : plural(role.permissions.length, "permission")}{role.node ? <>, <span className="mono">{role.node}</span></> : null}</span>
                </span>
                <ChevronRight size={16} className="muted" aria-hidden />
              </Link>
              <span className="row gap-1 entry-move">
                {role.owner ? null : (
                  <>
                    <IconButton label={`Move ${role.name} up`} icon={ArrowUp} disabled={index === 0} onClick={() => shift(index, -1)} />
                    <IconButton label={`Move ${role.name} down`} icon={ArrowDown} disabled={index === order.length - 1} onClick={() => shift(index, 1)} />
                  </>
                )}
              </span>
            </m.li>
          );
        })}
      </ol>
      <Reveal show={changed}>
        <div className="line unsaved"><span className="grow">The new order is not saved yet.</span>
          <Button onClick={() => setOrder(roles.filter((role) => !role.owner))}>Undo</Button><Button tone="primary" busy={save.isPending} onClick={() => save.mutate()}>Save order</Button></div>
      </Reveal>
    </Panel>
  );
}

function Origin({ data }: { data: Roles }) {
  const { always } = useProof();
  const ask = useAsk();
  const move = useAction(async (to: RoleSource) => {
    const { offlineStaff, onlineStaff, pendingRequests } = await read<SourcePreview>(`/roles/source/preview?to=${to}`);
    await ask(to === "NODES" ? {
      title: "Take roles from permission nodes?", danger: true, action: "Use permission nodes",
      body: `The permissions plugin decides from now on: whoever has no node loses their role, except Managers.${
        onlineStaff ? ` ${plural(onlineStaff, "staff member is", "staff members are")} online and checked right away.` : ""}${
        offlineStaff ? ` ${plural(offlineStaff, "staff member is", "staff members are")} offline and cannot use the Console until they join again.` : ""}`,
    } : {
      title: "Give roles in the Console?", danger: true, action: "Use the Console",
      body: `Everyone keeps the role they have now, and permission nodes no longer count.${pendingRequests ? ` ${plural(pendingRequests, "open request")} for a role will be dropped.` : ""}`,
    });
    return always("Change where roles come from", (proof) => change("/roles/source", { source: to }, proof));
  }, { done: "Saved", refresh: ["/roles", "/staff", "/dashboard"] });
  const check = useAction((enabled: boolean) => always("Change the check in game", (proof) => change("/roles/game-check", { enabled }, proof)), { done: "Saved", refresh: ["/roles", "/staff"] });
  return (
    <Panel title="Where roles come from">
      <div className="stack gap-4">
        <div><Segments<RoleSource> label="Where roles come from" value={data.source} onChange={(to) => move.mutate(to)} options={[{ value: "CONSOLE", label: "Console" }, { value: "NODES", label: "Permission nodes" }]} /></div>
        {data.source === "NODES" ? (
          <>
            <p className="soft">Staff get the role whose node they have, for example <code>{data.nodePrefix}{data.roles.find(({ node }) => node)?.node ?? "moderator"}</code> in LuckPerms. A higher role than before waits for your approval.</p>
            <StarNote roles={data.roles} team={TEAM} />
            <Toggle checked={data.gameCheck} disabled={check.isPending} onChange={(enabled) => check.mutate(enabled)} label="Confirm in game every day" hint="The Console only lets in staff whose role was seen in game within 24 hours." />
          </>
        ) : <p className="soft">You give and take roles on the {TEAM}.</p>}
      </div>
    </Panel>
  );
}
