import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ChevronDown, ChevronUp, Copy, Crown, Pencil, Plus, Trash2, TriangleAlert } from "lucide-react";
import { Fragment, useState, type FormEvent } from "react";
import { del, post, put } from "../../api/client";
import type { Permission, PermissionView, Roles, RoleView } from "../../api/types";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input, Select } from "../../ui/Field";
import { RoleSettings } from "./RoleSettings";
import { ROLES_KEY, STAFF_KEY, useRoles } from "./roles";

/** A change to the roles, and what it does in words for the code dialog. */
interface Change {
  action: (code?: string) => Promise<Roles>;
  what: string;
}

/** Saves a change with its own code and shows the roles the Core sends back. */
function useRoleChange() {
  const client = useQueryClient();
  const guarded = useStepUp();
  return useMutation({
    mutationFn: ({ action, what }: Change) => guarded(action, what),
    onSuccess: (roles) => {
      client.setQueryData(ROLES_KEY, roles);
      void client.invalidateQueries({ queryKey: STAFF_KEY });
    },
  });
}

/**
 * Roles and what each may do, only for Managers. The order is the rank: a role may revoke punishments of the
 * roles below it, punish staff below it and hand cases to its own rank or below. Manager is fixed on top.
 */
export default function RolesPage() {
  const { can } = useSession();
  const allowed = can("staff.manage");
  const roles = useRoles(allowed);
  const [editing, setEditing] = useState<RoleView | "new" | null>(null);
  const [deleting, setDeleting] = useState<RoleView | null>(null);
  // The order while someone rearranges it; saved at once, with one code.
  const [order, setOrder] = useState<number[] | null>(null);
  const reorder = useRoleChange();
  const remove = useRoleChange();

  if (!allowed) {
    return <p className="text-ink-2">Only Managers manage roles.</p>;
  }
  const saved = roles.data?.roles ?? [];
  const owner = saved.filter((role) => role.owner);
  const savedOrder = saved.filter((role) => !role.owner).map((role) => role.id);
  const ids = order ?? savedOrder;
  const movable = ids.map((id) => saved.find((role) => role.id === id)).filter((role) => role !== undefined);
  const list = [...owner, ...movable];
  const changed = order !== null && order.join() !== savedOrder.join();

  function move(index: number, by: -1 | 1) {
    const next = [...ids];
    const [id] = next.splice(index, 1);
    if (id !== undefined) {
      next.splice(index + by, 0, id);
      setOrder(next);
    }
  }

  function saveOrder() {
    reorder.mutate({
      action: (code) => put<Roles>("/roles/order", { ids }, code),
      what: `New order: ${movable.map((role) => role.name).join(", ")}`,
    }, { onSuccess: () => setOrder(null) });
  }
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex max-w-[64ch] flex-col gap-1">
          <h2 className="text-[1.25rem]">Roles</h2>
          <p className="text-ink-2">
            Most senior first. A role can revoke punishments of the roles below it, punish staff below it and hand cases
            to its own rank or below. Permissions apply in the Console and in game. Servers pick up changes within a
            minute.
          </p>
        </div>
        <Button variant="primary" icon={<Plus aria-hidden className="size-4" />} onClick={() => setEditing("new")}
          disabled={!roles.data}>
          New role
        </Button>
      </div>
      {roles.data ? <RoleSettings roles={roles.data} /> : null}
      {changed ? (
        <div className="sticky top-2 z-10 flex flex-wrap items-center justify-between gap-3 rounded-lg border
          border-bronze/50 bg-bronze-soft px-4 py-2.5">
          <span className="font-medium">The order changed. Ranks count only once it is saved.</span>
          <span className="flex gap-2">
            <Button size="sm" variant="quiet" onClick={() => setOrder(null)}>Undo</Button>
            <Button size="sm" variant="primary" pending={reorder.isPending} onClick={saveOrder}>Save order</Button>
          </span>
        </div>
      ) : null}
      {reorder.isError && !isStepUpCancelled(reorder.error) ? <ErrorNote error={reorder.error} /> : null}
      {roles.isPending ? <Loading /> : roles.isError ? <ErrorNote error={roles.error} /> : (
        <ol className="m-0 flex list-none flex-col gap-2 p-0">
          {list.map((role) => {
            const index = movable.indexOf(role);
            const moved = order !== null && savedOrder[index] !== role.id && !role.owner;
            return (
              <li key={role.id} className={`flex flex-wrap items-center gap-x-4 gap-y-2 rounded-lg border px-4 py-3
                transition-colors ${moved ? "border-bronze/60 bg-bronze-soft/40" : "border-line bg-surface"}`}>
                {role.owner ? (
                  <span className="flex w-16 justify-center text-bronze" title="Always on top">
                    <Crown aria-hidden className="size-5" />
                  </span>
                ) : (
                  <span className="flex w-16 gap-0.5">
                    <Button size="sm" variant="quiet" className="px-1.5" aria-label={`Move ${role.name} up`}
                      title="Move up" disabled={index === 0 || reorder.isPending}
                      onClick={() => move(index, -1)}>
                      <ChevronUp aria-hidden className="size-4" />
                    </Button>
                    <Button size="sm" variant="quiet" className="px-1.5" aria-label={`Move ${role.name} down`}
                      title="Move down" disabled={index === movable.length - 1 || reorder.isPending}
                      onClick={() => move(index, 1)}>
                      <ChevronDown aria-hidden className="size-4" />
                    </Button>
                  </span>
                )}
                <div className="flex min-w-[12rem] flex-1 flex-col gap-0.5">
                  <span className="font-semibold">{role.name}</span>
                  {role.node && roles.data ? (
                    <NodeLabel node={roles.data.nodePrefix + role.node} active={roles.data.source === "NODES"} />
                  ) : null}
                  <span className="text-[0.8125rem] text-ink-3">
                    {role.owner ? "Every permission, now and later. Cannot be changed."
                      : summary(role, roles.data?.permissions ?? [])}
                  </span>
                </div>
                <span className="text-[0.875rem] text-ink-2">
                  {role.members === 0 ? "nobody" : role.members === 1 ? "1 member" : `${role.members} members`}
                </span>
                {role.owner ? null : (
                  <span className="flex gap-1">
                    <Button size="sm" variant="quiet" icon={<Pencil aria-hidden className="size-3.5" />}
                      onClick={() => setEditing(role)}>Edit</Button>
                    <Button size="sm" variant="quiet" icon={<Trash2 aria-hidden className="size-3.5" />}
                      disabled={role.members > 0}
                      title={role.members > 0 ? "Give its members another role first" : undefined}
                      onClick={() => setDeleting(role)}>Delete</Button>
                  </span>
                )}
              </li>
            );
          })}
        </ol>
      )}
      {roles.data ? (
        <RoleDialog key={editing === "new" ? "new" : editing?.id ?? "closed"} role={editing} roles={roles.data}
          onClose={() => setEditing(null)} />
      ) : null}
      <Dialog open={deleting !== null} onClose={() => setDeleting(null)} title={`Delete the role ${deleting?.name ?? ""}?`}
        description="Nobody has it any more. Punishments issued under it keep its name in their history.">
        {remove.isError && !isStepUpCancelled(remove.error) ? <ErrorNote error={remove.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={() => setDeleting(null)}>Cancel</Button>
          <Button variant="danger" pending={remove.isPending} onClick={() => {
            const role = deleting;
            if (role) {
              remove.mutate({ action: (code) => del<Roles>(`/roles/${role.id}`, code), what: `Delete the role ${role.name}` },
                { onSuccess: () => setDeleting(null) });
            }
          }}>Delete role</Button>
        </DialogActions>
      </Dialog>
    </div>
  );
}

/** A role's node, to copy into the permission plugin; faded while roles come from the Console. */
function NodeLabel({ node, active }: { node: string; active: boolean }) {
  const [copied, setCopied] = useState(false);
  return (
    <span className={`flex items-center gap-1 ${active ? "" : "opacity-60"}`}>
      <code className="text-[0.8125rem]">{node}</code>
      <button type="button" className="rounded p-1 text-ink-3 hover:bg-surface-2 hover:text-ink"
        aria-label={`Copy ${node}`} title={copied ? "Copied" : "Copy"} onClick={() => {
          void navigator.clipboard.writeText(node).then(() => {
            setCopied(true);
            window.setTimeout(() => setCopied(false), 1500);
          });
        }}>
        <Copy aria-hidden className="size-3.5" />
      </button>
    </span>
  );
}

/** How many permissions of each group a role has, e.g. "Cases 3 of 5 · Punishments 2 of 9". */
function summary(role: RoleView, permissions: PermissionView[]) {
  if (role.permissions.length === 0) {
    return "No permissions";
  }
  const groups = new Map<string, [number, number]>();
  for (const permission of permissions.filter((p) => p.assignable)) {
    const [has, of] = groups.get(permission.group) ?? [0, 0];
    groups.set(permission.group, [has + (role.permissions.includes(permission.key) ? 1 : 0), of + 1]);
  }
  return [...groups].filter(([, [has]]) => has > 0).map(([group, [has, of]]) => `${group} ${has} of ${of}`).join(" · ");
}

function RoleDialog({ role, roles, onClose }: { role: RoleView | "new" | null; roles: Roles; onClose: () => void }) {
  const existing = role !== null && role !== "new" ? role : null;
  const [name, setName] = useState(existing?.name ?? "");
  // Empty for a new role: the Core takes the name, e.g. "Senior Mod" becomes senior_mod.
  const [node, setNode] = useState(existing?.node ?? "");
  const [chosen, setChosen] = useState<Set<Permission>>(new Set(existing?.permissions ?? []));
  const [secondApproval, setSecondApproval] = useState(existing?.secondApproval ?? false);
  const nodesActive = roles.source === "NODES";
  const suggested = name.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "");
  const nodeError = node === roles.probe ? `${roles.nodePrefix}${roles.probe} is reserved for recognising wildcards`
    : roles.roles.some((other) => other.node === (node || suggested) && other.id !== existing?.id)
      ? `Another role already uses ${roles.nodePrefix}${node || suggested}` : null;
  const save = useRoleChange();
  const groups = [...new Set(roles.permissions.map((permission) => permission.group))];

  function toggle(key: Permission, on: boolean) {
    setChosen((current) => {
      const next = new Set(current);
      if (on) {
        next.add(key);
      } else {
        next.delete(key);
      }
      return next;
    });
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    const body = { name, permissions: [...chosen], node, secondApproval: secondApproval && chosen.has("punish.permanent") };
    save.mutate({
      action: (code) => existing ? put<Roles>(`/roles/${existing.id}`, body, code) : post<Roles>("/roles", body, code),
      what: existing ? `Change the role ${existing.name}` : `Create the role ${name.trim()}`,
    }, { onSuccess: onClose });
  }

  return (
    <Dialog open={role !== null} onClose={onClose} size="wide"
      title={existing ? `Edit ${existing.name}` : "New role"}
      description={existing ? "Changes apply to everyone with this role."
        : "New roles start at the bottom. Move them up afterwards. Saving needs a code."}>
      <form onSubmit={submit} className="flex flex-col gap-5">
        <div className="flex flex-wrap items-end gap-3">
          <Field label="Name" className="min-w-48 flex-1">
            <Input name="role-name" value={name} onChange={(event) => setName(event.target.value)} maxLength={32}
              autoComplete="off" required autoFocus />
          </Field>
          {existing ? null : (
            <Field label="Start from" className="w-56">
              <Select defaultValue="" onChange={(event) => {
                const template = roles.roles.find((other) => other.id === Number(event.target.value));
                setChosen(new Set((template?.permissions ?? []).filter((key) =>
                  roles.permissions.find((permission) => permission.key === key)?.assignable)));
              }}>
                <option value="">Nothing</option>
                {roles.roles.filter((other) => !other.owner).map((other) => (
                  <option key={other.id} value={other.id}>{other.name}</option>
                ))}
              </Select>
            </Field>
          )}
        </div>
        <Field label="Permission node" error={nodeError}
          hint={nodesActive ? "Give this node to the role's members with your permission plugin on the proxy."
            : undefined}>
          <span className={`field flex items-center gap-0 p-0 focus-within:outline-2 ${nodesActive ? ""
            : "bg-surface-2 text-ink-2"}`}>
            <span className="select-none py-2 pl-3 font-mono text-[0.875rem] text-ink-3" aria-hidden>
              {roles.nodePrefix}
            </span>
            <Input name="role-node" value={node} placeholder={suggested || "moderator"} maxLength={32}
              autoComplete="off" spellCheck={false} aria-label={`Permission node after ${roles.nodePrefix}`}
              className="border-0 bg-transparent pl-0 font-mono shadow-none focus:outline-none"
              onChange={(event) => setNode(event.target.value.toLowerCase().replace(/[^a-z0-9_-]/g, ""))} />
          </span>
        </Field>
        {nodesActive ? null : (
          <p className="-mt-3 flex items-start gap-2 text-[0.8125rem] text-bronze">
            <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
            Roles are given out in the Console right now, so this node is not checked. It takes effect once roles come
            from permission nodes.
          </p>
        )}
        <div className="grid gap-x-6 gap-y-5 md:grid-cols-2">
          {groups.map((group) => (
            <fieldset key={group} className="m-0 flex flex-col gap-1.5 border-0 p-0">
              <legend className="mb-1 text-[0.8125rem] font-semibold uppercase tracking-wide text-ink-3">{group}</legend>
              {roles.permissions.filter((permission) => permission.group === group).map((permission) => (
                <Fragment key={permission.key}>
                  <label className={`flex items-start gap-2.5 rounded-md px-2 py-1.5
                    ${permission.assignable ? "cursor-pointer hover:bg-surface-2" : "opacity-60"}`}>
                    <input type="checkbox" className="mt-1 accent-[var(--teal)]" disabled={!permission.assignable}
                      checked={chosen.has(permission.key)}
                      onChange={(event) => toggle(permission.key, event.target.checked)} />
                    <span className="flex flex-col">
                      <span>{permission.description}</span>
                      <span className="font-mono text-xs text-ink-3">
                        {permission.key}{permission.assignable ? "" : " · only Managers"}
                      </span>
                    </span>
                  </label>
                  {permission.key === "punish.permanent" ? (
                    <label className={`ml-6 flex items-start gap-2.5 rounded-md px-2 py-1.5
                      ${chosen.has(permission.key) ? "cursor-pointer hover:bg-surface-2" : "opacity-60"}`}>
                      <input type="checkbox" className="mt-1 accent-[var(--teal)]" disabled={!chosen.has(permission.key)}
                        checked={secondApproval && chosen.has(permission.key)}
                        onChange={(event) => setSecondApproval(event.target.checked)} />
                      <span className="flex flex-col">
                        <span>Only with a second approval</span>
                        <span className="text-xs text-ink-3">
                          Someone of at least the same rank has to approve. Not allowed in game.
                        </span>
                      </span>
                    </label>
                  ) : null}
                </Fragment>
              ))}
            </fieldset>
          ))}
        </div>
        {save.isError && !isStepUpCancelled(save.error) ? <ErrorNote error={save.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={save.isPending} disabled={!name.trim() || nodeError !== null}>
            {existing ? "Save changes" : "Create role"}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
