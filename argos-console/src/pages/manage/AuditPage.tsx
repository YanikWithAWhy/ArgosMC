import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { get, query } from "../../api/client";
import type { AuditPage as Page } from "../../api/types";
import { actionName, formatAuditValue } from "../../lib/audit";
import { formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";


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
          <p className="text-ink-2">Every punishment, verdict, login and change, with the staff member behind it.</p>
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
                <th scope="col" className="py-2 pr-4 font-medium">Time</th>
                <th scope="col" className="py-2 pr-4 font-medium">Staff member</th>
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
                      <span key={key} className="mr-3 inline-block">{key}: {formatAuditValue(value)}</span>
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
