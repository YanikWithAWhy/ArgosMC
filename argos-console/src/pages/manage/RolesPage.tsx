import { ChevronDown, ChevronUp, Copy, Crown, Pencil, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { del, put } from "../../api/client";
import type { PermissionView, Roles, RoleView } from "../../api/types";
import { useSession } from "../../session/session";
import { isStepUpCancelled } from "../../session/stepUp";
import { ErrorNote, Loading } from "../../ui/bits";
import { Button, buttonClass } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { RoleSettings } from "./RoleSettings";
import { useRoleChange, useRoles } from "./roles";

/**
 * Roles and what each may do, only for Managers. The order is the rank, which the rules of each role compare where
 * ranks matter. Manager is fixed on top. Each role opens in its own editor.
 */
export default function RolesPage() {
  const { can } = useSession();
  const allowed = can("staff.manage");
  const roles = useRoles(allowed);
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
            Most senior first. The rank counts where a role's rules compare ranks: for revoking, punishing staff, handing
            cases on and correcting verdicts. Permissions apply in the Console and in game. Servers pick up changes
            within a minute.
          </p>
        </div>
        <Link to="/manage/roles/new" className={buttonClass("primary")}>
          <Plus aria-hidden className="size-4" /> New role
        </Link>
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
                  <Link to={`/manage/roles/${role.id}`} className="w-fit font-semibold text-ink no-underline
                    hover:underline">{role.name}</Link>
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
                    <Link to={`/manage/roles/${role.id}`} className={buttonClass("quiet", "sm")}>
                      <Pencil aria-hidden className="size-3.5" /> Edit
                    </Link>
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
