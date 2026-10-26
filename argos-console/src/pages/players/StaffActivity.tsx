import { Link } from "react-router";
import { useStaffActivity } from "../../api/queries";
import { actionName, formatAuditValue } from "../../lib/audit";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading, When } from "../../ui/bits";
import { Button } from "../../ui/Button";

/** Details that only repeat what the line already says, or ids nobody can use here. */
const HIDDEN_DETAILS = new Set(["note", "player"]);

/** What the staff did about this player, newest first: notes, cases, punishments, roles. */
export function StaffActivity({ playerId }: { playerId: string }) {
  const { can } = useSession();
  const activity = useStaffActivity(playerId);
  const entries = activity.data?.pages.flatMap((page) => page.entries) ?? [];
  if (activity.isPending) {
    return <Loading label="Loading what the team did…" />;
  }
  if (activity.isError) {
    return <ErrorNote error={activity.error} />;
  }
  return (
    <div className="flex flex-col gap-3">
      <p className="text-ink-2">
        {can("audit.view")
          ? "Everything the team did about this player, including who looked at the score or the connections."
          : "Everything the team did about this player. Who only looked is in the audit log."}
      </p>
      {entries.length === 0 ? (
        <Empty title="Nobody from the team has done anything about this player yet" />
      ) : (
        <ol className="m-0 flex list-none flex-col p-0">
          {entries.map((entry) => {
            const details = Object.entries(entry.details ?? {}).filter(([key]) => !HIDDEN_DETAILS.has(key));
            const caseId = typeof entry.details?.case === "number" ? entry.details.case : null;
            return (
              <li key={entry.id} className="flex flex-col gap-0.5 border-b border-line py-2.5 last:border-0">
                <p>
                  <span className="font-medium">{entry.actor
                    ? <Link to={`/players/${entry.actor.id}`} className="no-underline hover:underline">{entry.actor.name}</Link>
                    : "Argos"}</span>{" "}
                  <span className="text-ink-2">{actionName(entry.action).toLowerCase()}</span>
                  <span className="text-ink-3">, <When at={entry.at} /></span>
                </p>
                {details.length > 0 || caseId !== null ? (
                  <p className="flex flex-wrap gap-x-3 text-[0.8125rem] text-ink-3">
                    {caseId !== null ? <Link to={`/cases/${caseId}`} className="link">case #{caseId}</Link> : null}
                    {details.filter(([key]) => key !== "case").map(([key, value]) => (
                      <span key={key}>{key}: {formatAuditValue(value)}</span>
                    ))}
                  </p>
                ) : null}
              </li>
            );
          })}
        </ol>
      )}
      {activity.hasNextPage ? (
        <div>
          <Button size="sm" pending={activity.isFetchingNextPage} onClick={() => void activity.fetchNextPage()}>
            Show older entries
          </Button>
        </div>
      ) : null}
    </div>
  );
}
