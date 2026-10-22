import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { get, query } from "../../api/client";
import type { AuditPage as Page } from "../../api/types";
import { formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";

const ACTION_NAMES: Record<string, string> = {
  case_opened: "Opened a case",
  case_assigned: "Assigned a case",
  case_on_hold: "Put a case on hold",
  case_resumed: "Resumed a case",
  case_verdict: "Gave a verdict",
  case_reopened: "Corrected a verdict",
  note_added: "Wrote a note",
  punish: "Punished in game",
  kick: "Kicked",
  quick_mute: "Muted",
  security_ban: "Security ban",
  revoke: "Revoked a punishment",
  view_addresses: "Looked at connections",
  view_score_breakdown: "Looked at a score breakdown",
  catalog_created: "Added a catalogue reason",
  catalog_updated: "Changed a catalogue reason",
  emergency_on: "Emergency mode on",
  emergency_off: "Emergency mode off",
  emergency_expired: "Emergency mode ran out",
  server_added: "Added a server",
  server_token_rotated: "Replaced a server token",
  server_revoked: "Revoked a server",
  staff_role_set: "Gave a role",
  staff_role_removed: "Took a role away",
  role_created: "Created a role",
  role_updated: "Changed a role",
  roles_reordered: "Reordered the roles",
  role_deleted: "Deleted a role",
  console_setup_link: "Asked for a setup link",
  console_account_created: "Set up a Console account",
  console_account_approved: "Approved a Console account",
  console_account_locked: "Locked a Console account",
  console_account_unlocked: "Unlocked a Console account",
  console_account_reset: "Reset a Console account",
  console_login: "Logged in",
  console_login_failed: "Failed to log in",
  console_confirm_rejected: "Rejected a login in game",
  console_logout: "Logged out",
  console_logout_others: "Ended all other sessions",
  console_session_ended: "Ended a session",
  console_step_up: "Confirmed with a code",
  console_password_changed: "Changed the password",
  console_backup_codes: "Made new backup codes",
  console_backup_code_used: "Used a backup code",
};

const actionName = (action: string) => ACTION_NAMES[action] ?? action.replaceAll("_", " ");

/** Everything staff did, newest first. Only ever added to; old entries leave after the retention period. */
export default function AuditPage() {
  const { can } = useSession();
  const [action, setAction] = useState("");
  const actions = useQuery({
    queryKey: ["audit", "actions"],
    queryFn: () => get<{ actions: string[] }>("/audit/actions"),
    enabled: can("audit.view"),
  });
  const log = useInfiniteQuery({
    queryKey: ["audit", action],
    queryFn: ({ pageParam }) => get<Page>(`/audit${query({ action, before: pageParam })}`),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
    enabled: can("audit.view"),
  });
  if (!can("audit.view")) {
    return <p className="text-ink-2">Your role cannot read the audit log.</p>;
  }
  const entries = log.data?.pages.flatMap((page) => page.entries) ?? [];
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="flex max-w-[64ch] flex-col gap-1">
          <h2 className="text-[1.25rem]">Audit log</h2>
          <p className="text-ink-2">Every punishment, verdict, login and change, with who did it.</p>
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="audit-action" className="text-[0.8125rem] font-medium">Action</label>
          <select id="audit-action" value={action} onChange={(event) => setAction(event.target.value)} className="field w-auto">
            <option value="">All actions</option>
            {actions.data?.actions.map((value) => <option key={value} value={value}>{actionName(value)}</option>)}
          </select>
        </div>
      </div>
      {log.isPending ? <Loading /> : log.isError ? <ErrorNote error={log.error} /> : entries.length === 0 ? (
        <Empty title="Nothing logged yet" />
      ) : (
        <div className="overflow-x-auto">
          <table className="dense w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">When</th>
                <th scope="col" className="py-2 pr-4 font-medium">Who</th>
                <th scope="col" className="py-2 pr-4 font-medium">Action</th>
                <th scope="col" className="py-2 pr-4 font-medium">Concerning</th>
                <th scope="col" className="py-2 font-medium">Details</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((entry) => (
                <tr key={entry.id} className="border-b border-line align-top">
                  <td className="whitespace-nowrap py-2 pr-4 text-ink-2">{formatDateTime(entry.at)}</td>
                  <td className="py-2 pr-4">{entry.actor ? entry.actor.name : <span className="text-ink-3">Argos</span>}</td>
                  <td className="py-2 pr-4 font-medium">{actionName(entry.action)}</td>
                  <td className="py-2 pr-4">
                    {entry.target ? <Link to={`/players/${entry.target.id}`} className="link">{entry.target.name}</Link> : "—"}
                  </td>
                  <td className="py-2 text-[0.8125rem] text-ink-2">
                    {entry.details ? Object.entries(entry.details).map(([key, value]) => (
                      <span key={key} className="mr-3 inline-block">{key}: {formatValue(value)}</span>
                    )) : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {log.hasNextPage ? (
        <div><Button size="sm" pending={log.isFetchingNextPage} onClick={() => void log.fetchNextPage()}>Show older entries</Button></div>
      ) : null}
    </div>
  );
}

function formatValue(value: unknown): string {
  if (Array.isArray(value)) {
    // Numbers are punishment ids; anything else, like permissions, stays as it is.
    return value.map((item) => typeof item === "number" ? `#${item}` : String(item)).join(", ") || "none";
  }
  return typeof value === "object" && value !== null ? JSON.stringify(value) : String(value);
}
