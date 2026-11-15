import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { KeyRound, TriangleAlert } from "lucide-react";
import { useState } from "react";
import { get, put } from "../../api/client";
import type { Roles, RoleSource, SwitchPreview } from "../../api/types";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { ROLES_KEY, STAFF_KEY } from "./roles";

const SOURCE_NAMES: Record<RoleSource, string> = {
  NODES: "Permission nodes",
  CONSOLE: "The Console",
};

/** Saves a setting with its own code and shows the roles the Core sends back. */
function useSettingChange() {
  const client = useQueryClient();
  const guarded = useStepUp();
  return useMutation({
    mutationFn: ({ action, what }: { action: (code?: string) => Promise<Roles>; what: string }) => guarded(action, what),
    onSuccess: (roles) => {
      client.setQueryData(ROLES_KEY, roles);
      void client.invalidateQueries({ queryKey: STAFF_KEY });
    },
  });
}

/**
 * Where roles come from, and whether the Console wants each role confirmed in game. Both change only after a
 * warning that says what follows.
 */
export function RoleSettings({ roles }: { roles: Roles }) {
  const [switching, setSwitching] = useState<RoleSource | null>(null);
  const [disablingCheck, setDisablingCheck] = useState(false);
  const change = useSettingChange();
  const nodes = roles.source === "NODES";
  const other: RoleSource = nodes ? "CONSOLE" : "NODES";

  function setGameCheck(enabled: boolean) {
    change.mutate({
      action: (code) => put<Roles>("/roles/game-check", { enabled }, code),
      what: enabled ? "Require a confirmation in game for the Console" : "Stop requiring a confirmation in game",
    }, { onSuccess: () => setDisablingCheck(false) });
  }

  return (
    <section aria-labelledby="role-source" className="flex flex-col gap-4 rounded-xl border border-line bg-surface p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex max-w-[60ch] flex-col gap-1">
          <h3 id="role-source" className="flex items-center gap-2">
            <KeyRound aria-hidden className="size-4 text-teal" />
            Roles come from: {SOURCE_NAMES[roles.source]}
          </h3>
          <p className="text-ink-2">
            {nodes ? (
              <>Give staff the node of their role with your permission plugin on the proxy, e.g.{" "}
                <code>{roles.nodePrefix}moderator</code>. The highest role counts. Lower roles apply right away. Higher
                  ones wait for a Manager to confirm them under Staff. Manager can only be given out here.</>
            ) : (
              <>Roles are given out under Staff. Permission nodes are not checked.</>
            )}
          </p>
        </div>
        <Button variant="secondary" onClick={() => setSwitching(other)}>
          Switch to {SOURCE_NAMES[other].toLowerCase()}
        </Button>
      </div>
      <label className={`flex items-start gap-2.5 ${nodes ? "" : "opacity-60"}`}>
        <input type="checkbox" className="mt-1 accent-[var(--teal)]" checked={roles.gameCheck}
          disabled={change.isPending}
          onChange={(event) => event.target.checked ? setGameCheck(true) : setDisablingCheck(true)} />
        <span className="flex flex-col">
          <span>Console only for staff whose role was confirmed in game within the last 24 hours</span>
          <span className="text-[0.8125rem] text-ink-3">
            {nodes ? "Recommended. Applies while roles come from permission nodes."
              : "Applies once roles come from permission nodes."}
          </span>
        </span>
      </label>
      {change.isError && !isStepUpCancelled(change.error) ? <ErrorNote error={change.error} /> : null}
      <SwitchDialog to={switching} roles={roles} onClose={() => setSwitching(null)} change={change} />
      <Dialog open={disablingCheck} onClose={() => setDisablingCheck(false)}
        title="Stop requiring a confirmation in game?"
        description="Staff can then use the Console even if they have not been on the network for a long time.">
        <div className="flex gap-2.5 rounded-md border border-bronze/50 bg-bronze-soft px-3 py-2.5">
          <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0 text-bronze" />
          <p>
            Without LuckPerms, Argos only learns about a removed node when the person joins. Until then, someone whose
            node was taken away while they were offline could still log into the Console with their old role.
          </p>
        </div>
        <DialogActions>
          <Button variant="quiet" onClick={() => setDisablingCheck(false)}>Keep it on</Button>
          <Button variant="danger" pending={change.isPending} onClick={() => setGameCheck(false)}>Turn it off</Button>
        </DialogActions>
      </Dialog>
    </section>
  );
}

function SwitchDialog({ to, roles, onClose, change }: {
  to: RoleSource | null;
  roles: Roles;
  onClose: () => void;
  change: ReturnType<typeof useSettingChange>;
}) {
  const preview = useQuery({
    queryKey: ["roles", "source-preview", to],
    queryFn: () => get<SwitchPreview>(`/roles/source/preview?to=${to}`),
    enabled: to !== null,
  });
  return (
    <Dialog open={to !== null} onClose={onClose}
      title={to === "NODES" ? "Take roles from permission nodes?" : "Give out roles in the Console?"}>
      {preview.isPending ? <Loading /> : preview.isError ? <ErrorNote error={preview.error} /> : (
        <div className="flex flex-col gap-3">
          {to === "NODES" ? (
            <>
              <p>
                From now on, roles follow the <code>{roles.nodePrefix}</code> nodes. Argos checks everyone right away:
              </p>
              <ul className="m-0 flex flex-col gap-1.5 pl-5">
                <li>
                  <strong>{count(preview.data.onlineStaff, "staff member")} online</strong> are checked now. A lower
                    role, or none, applies right away. A higher one waits for your confirmation under Staff.
                </li>
                <li>
                  <strong>{count(preview.data.offlineStaff, "staff member")} not online</strong> lose Console access
                  at once, until they join the network again and their role is checked.
                </li>
                <li>Managers keep their role. Manager can only be given out in the Console.</li>
              </ul>
              <p className="text-ink-2">
                Make sure the nodes are in your permission plugin first, or staff lose their roles.
              </p>
            </>
          ) : (
            <>
              <p>Everyone keeps the role they have right now, and from now on roles are given out under Staff.</p>
              {preview.data.pendingRequests > 0 ? (
                <p>
                  {count(preview.data.pendingRequests, "higher role")} waiting for confirmation{" "}
                  {preview.data.pendingRequests === 1 ? "is" : "are"} dropped.
                </p>
              ) : null}
              <p className="text-ink-2">Permission nodes are no longer checked.</p>
            </>
          )}
        </div>
      )}
      {change.isError && !isStepUpCancelled(change.error) ? <ErrorNote error={change.error} /> : null}
      <DialogActions>
        <Button variant="quiet" onClick={onClose}>Cancel</Button>
        <Button variant="primary" pending={change.isPending} disabled={!preview.data} onClick={() => {
          if (to) {
            change.mutate({
              action: (code) => put<Roles>("/roles/source", { source: to }, code),
              what: to === "NODES" ? "Take roles from permission nodes" : "Give out roles in the Console",
            }, { onSuccess: onClose });
          }
        }}>Switch</Button>
      </DialogActions>
    </Dialog>
  );
}

function count(value: number, noun: string) {
  return `${value} ${noun}${value === 1 ? "" : "s"}`;
}
