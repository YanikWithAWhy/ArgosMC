import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { del, get, post, put } from "../../api/client";
import type { RoleView, StaffRow } from "../../api/types";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Loading, OnlineDot, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input, Select, TextArea } from "../../ui/Field";
import { ROLES_KEY, STAFF_KEY, useRoles } from "./roles";

/**
 * Who is staff, and who may use the Console; only for Managers. Roles come from permission nodes or are given out
 * here, see Roles; higher roles from nodes wait here for a Manager. Every change needs its own code from the
 * authenticator app.
 */
export default function StaffPage() {
  const { can, me } = useSession();
  const allowed = can("staff.manage");
  const staff = useQuery({ queryKey: STAFF_KEY, queryFn: () => get<StaffRow[]>("/staff"), enabled: allowed });
  const roles = useRoles(allowed);
  const [locking, setLocking] = useState<StaffRow | null>(null);
  const [resetting, setResetting] = useState<StaffRow | null>(null);
  const act = useStaffAction();

  if (!allowed) {
    return <p className="text-ink-2">Only Managers manage staff and Console access.</p>;
  }
  const roleList = roles.data?.roles ?? [];
  const nodes = roles.data?.source === "NODES";
  // With roles from nodes, only Manager is given out here.
  const assignable = nodes ? roleList.filter((role) => role.owner) : roleList;
  const pending = staff.data?.filter((row) => row.account?.status === "PENDING") ?? [];
  const requests = staff.data?.filter((row) => row.request?.status === "PENDING") ?? [];
  return (
    <div className="flex flex-col gap-8">
      <div className="flex max-w-[64ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Staff and access</h2>
        <p className="text-ink-2">
          {nodes ? "Roles come from permission nodes on the proxy. Only Manager is given out here. A higher role from "
            + "a node waits for your confirmation below."
            : "Roles are given out here. Permission plugins do not grant any."} Changes reach the servers within a minute.
        </p>
      </div>
      {act.isError && !isStepUpCancelled(act.error) ? <ErrorNote error={act.error} /> : null}
      {staff.isPending ? <Loading /> : staff.isError ? <ErrorNote error={staff.error} /> : (
        <>
          {requests.length > 0 ? (
            <section aria-labelledby="requests" className="flex flex-col gap-3 rounded-xl border border-bronze/50 bg-bronze-soft p-4">
              <h3 id="requests">Higher roles from permission nodes</h3>
              <p className="text-ink-2">
                These players got the node of a higher role. Until you confirm, they keep the role they had.
              </p>
              <ul className="m-0 flex list-none flex-col gap-2 p-0">
                {requests.map((row) => (
                  <li key={row.id} className="flex flex-wrap items-center gap-3">
                    <span className="font-semibold">{row.name}</span>
                    <span className="text-ink-2">
                      {row.role ? row.role.name : "no role"} → <strong>{row.request!.role}</strong>
                    </span>
                    <span className="text-[0.8125rem] text-ink-3">
                      <When at={row.request!.requestedAt} />{row.request!.server ? ` via ${row.request!.server}` : ""}
                    </span>
                    <span className="ml-auto flex gap-2">
                      <Button size="sm" variant="primary" disabled={row.id === me.id} onClick={() => act.mutate({
                        action: (code) => post(`/staff/${row.id}/role-request/approve`, {}, code),
                        what: `Give ${row.name} the role ${row.request!.role}`,
                      })}>Confirm</Button>
                      <Button size="sm" variant="quiet" onClick={() => act.mutate({
                        action: (code) => post(`/staff/${row.id}/role-request/decline`, {}, code),
                        what: `Decline the role ${row.request!.role} for ${row.name}`,
                      })}>Decline</Button>
                    </span>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          {pending.length > 0 ? (
            <section aria-labelledby="pending" className="flex flex-col gap-3 rounded-xl border border-bronze/50 bg-bronze-soft p-4">
              <h3 id="pending">Waiting for approval</h3>
              <p className="text-ink-2">
                Approve only after the person confirmed to you, outside of Argos, that they set up this account.
              </p>
              <ul className="m-0 flex list-none flex-col gap-2 p-0">
                {pending.map((row) => (
                  <li key={row.id} className="flex flex-wrap items-center gap-3">
                    <span className="font-semibold">{row.name}</span>
                    <span className="text-ink-2">{row.role ? row.role.name : "no role"}</span>
                    <span className="text-[0.8125rem] text-ink-3">set up <When at={row.account!.createdAt} /></span>
                    <span className="ml-auto flex gap-2">
                      <Button size="sm" variant="primary" disabled={!row.role}
                        onClick={() => act.mutate({
                          action: (code) => post(`/staff/${row.id}/approve`, {}, code),
                          what: `Approve ${row.name}’s Console account`,
                        })}>Approve</Button>
                      <Button size="sm" variant="quiet" onClick={() => setResetting(row)}>Reject</Button>
                    </span>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          <AddStaff roles={assignable} nodes={nodes} />
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-left">
              <thead>
                <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                  <th scope="col" className="py-2 pr-4 font-medium">Name</th>
                  <th scope="col" className="py-2 pr-4 font-medium">Role</th>
                  <th scope="col" className="py-2 pr-4 font-medium">Console</th>
                  <th scope="col" className="py-2 font-medium"><span className="sr-only">Actions</span></th>
                </tr>
              </thead>
              <tbody>
                {staff.data.map((row) => (
                  <tr key={row.id} className="border-b border-line align-top">
                    <td className="py-2.5 pr-4">
                      <span className="flex items-center gap-2 font-medium">{row.name}<OnlineDot online={row.online} /></span>
                    </td>
                    <td className="py-2 pr-4">
                      {row.id === me.id || (nodes && row.role && !row.role.owner) ? (
                        <span className="flex flex-col">
                          <span>{row.role ? row.role.name : "—"}</span>
                          {nodes && row.role && !row.role.owner ? (
                            <span className="text-[0.8125rem] text-ink-3">from a permission node</span>
                          ) : null}
                          {row.request?.status === "DECLINED" ? (
                            <span className="text-[0.8125rem] text-ink-3">{row.request.role} declined</span>
                          ) : null}
                        </span>
                      ) : (
                        <RoleSelect row={row} roles={assignable} onChange={(roleId) => act.mutate(roleId !== null ? {
                          action: (code) => put(`/staff/${row.id}/role`, { roleId }, code),
                          what: `Give ${row.name} the role ${roleList.find((role) => role.id === roleId)?.name ?? ""}`,
                        } : {
                          action: (code) => del(`/staff/${row.id}/role`, code),
                          what: `Take ${row.name}’s role away`,
                        })} />
                      )}
                    </td>
                    <td className="py-2.5 pr-4">
                      <AccountState row={row} />
                      {row.account && !row.confirmed ? (
                        <span className="block text-[0.8125rem] text-bronze">Has to join the network to log in</span>
                      ) : null}
                    </td>
                    <td className="py-2 text-right">
                      {row.id !== me.id && row.account ? (
                        <span className="flex justify-end gap-1">
                          {row.account.status === "LOCKED" ? (
                            <Button size="sm" variant="quiet" onClick={() => act.mutate({
                              action: (code) => post(`/staff/${row.id}/unlock`, {}, code),
                              what: `Unlock ${row.name}’s Console account`,
                            })}>
                              Unlock
                            </Button>
                          ) : row.account.status === "ACTIVE" ? (
                            <Button size="sm" variant="quiet" onClick={() => setLocking(row)}>Lock</Button>
                          ) : null}
                          <Button size="sm" variant="quiet" onClick={() => setResetting(row)}>Reset</Button>
                        </span>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
      <LockDialog row={locking} onClose={() => setLocking(null)} />
      <Dialog open={resetting !== null} onClose={() => setResetting(null)}
        title={`Delete ${resetting?.name ?? ""}’s Console account?`}
        description="Their password, authenticator and backup codes stop working at once. They can set up a new account with /console setup, which needs your approval again. Their role in game stays.">
        <DialogActions>
          <Button variant="quiet" onClick={() => setResetting(null)}>Cancel</Button>
          <Button variant="danger" pending={act.isPending} onClick={() => {
            const row = resetting;
            if (row) {
              act.mutate({
                action: (code) => post(`/staff/${row.id}/reset`, {}, code),
                what: `Delete ${row.name}’s Console account`,
              }, { onSettled: () => setResetting(null) });
            }
          }}>Delete account</Button>
        </DialogActions>
      </Dialog>
    </div>
  );
}

function useStaffAction() {
  const client = useQueryClient();
  const guarded = useStepUp();
  return useMutation({
    mutationFn: ({ action, what }: { action: (code?: string) => Promise<unknown>; what: string }) =>
      guarded(action, what),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: STAFF_KEY });
      void client.invalidateQueries({ queryKey: ROLES_KEY });
    },
  });
}

function RoleSelect({ row, roles, onChange }: {
  row: StaffRow;
  roles: RoleView[];
  onChange: (roleId: number | null) => void;
}) {
  return (
    <>
      <label htmlFor={`role-${row.id}`} className="sr-only">Role of {row.name}</label>
      <select id={`role-${row.id}`} value={row.role?.id ?? ""} className="field h-9 min-h-9 w-auto py-1"
        onChange={(event) => onChange(event.target.value ? Number(event.target.value) : null)}>
        <option value="">No role</option>
        {roles.map((role) => <option key={role.id} value={role.id}>{role.name}</option>)}
      </select>
    </>
  );
}

function AccountState({ row }: { row: StaffRow }) {
  if (!row.account) {
    return <span className="text-ink-3">No account</span>;
  }
  switch (row.account.status) {
    case "ACTIVE":
      return (
        <span className="text-[0.875rem]">
          Active
          <span className="block text-[0.8125rem] text-ink-3">
            {row.account.lastLoginAt ? <>last login <When at={row.account.lastLoginAt} /></> : "never logged in"}
          </span>
        </span>
      );
    case "PENDING":
      return <span className="font-medium text-bronze">Waiting for approval</span>;
    case "LOCKED":
      return (
        <span className="text-[0.875rem] text-p1">
          Locked
          {row.account.statusReason ? <span className="block text-[0.8125rem] text-ink-2">{row.account.statusReason}</span> : null}
        </span>
      );
  }
}

function AddStaff({ roles, nodes }: { roles: RoleView[]; nodes: boolean }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [name, setName] = useState("");
  const [chosen, setChosen] = useState<number | null>(null);
  // The lowest role until someone picks another, so nobody gets more than meant by accident.
  const roleId = chosen ?? roles.at(-1)?.id ?? null;
  const add = useMutation({
    mutationFn: () => guarded((code) => post<StaffRow[]>("/staff", { name, roleId }, code),
      `Give ${name.trim()} the role ${roles.find((role) => role.id === roleId)?.name ?? ""}`),
    onSuccess: (rows) => {
      client.setQueryData(STAFF_KEY, rows);
      void client.invalidateQueries({ queryKey: ROLES_KEY });
      setName("");
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    add.mutate();
  }
  return (
    <form onSubmit={submit} className="flex flex-col gap-3">
      <h3>{nodes ? "Make someone a Manager" : "Give someone a role"}</h3>
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Minecraft name" className="min-w-48 flex-1">
          <Input name="player" value={name} onChange={(event) => setName(event.target.value)} autoComplete="off"
            spellCheck={false} required />
        </Field>
        <Field label="Role" className="w-48">
          <Select value={roleId ?? ""} onChange={(event) => setChosen(Number(event.target.value))}>
            {roles.map((role) => <option key={role.id} value={role.id}>{role.name}</option>)}
          </Select>
        </Field>
        <Button type="submit" variant="primary" pending={add.isPending} disabled={roleId === null}>Give role</Button>
      </div>
      <p className="text-[0.8125rem] text-ink-3">
        They need to have joined the network once.{nodes ? " Other roles come from permission nodes." : ""}
      </p>
      {add.isError && !isStepUpCancelled(add.error) ? <ErrorNote error={add.error} /> : null}
    </form>
  );
}

function LockDialog({ row, onClose }: { row: StaffRow | null; onClose: () => void }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [reason, setReason] = useState("");
  const lock = useMutation({
    mutationFn: () => guarded((code) => post<StaffRow[]>(`/staff/${row?.id}/lock`, { reason }, code),
      `Lock ${row?.name ?? ""}’s Console account`),
    onSuccess: (rows) => {
      client.setQueryData(STAFF_KEY, rows);
      setReason("");
      onClose();
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    lock.mutate();
  }
  return (
    <Dialog open={row !== null} onClose={onClose} title={`Lock ${row?.name ?? ""}’s Console account?`}
      description="They are logged out everywhere and cannot log in until a Manager unlocks the account. Their role in game stays.">
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Reason">
          <TextArea value={reason} onChange={(event) => setReason(event.target.value)} required autoFocus />
        </Field>
        {lock.isError && !isStepUpCancelled(lock.error) ? <ErrorNote error={lock.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="danger" type="submit" pending={lock.isPending}>Lock account</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
