import { Clock, Lock, UserRound } from "lucide-react";
import type { CaseRow } from "../../api/types";
import { formatDateTime, RESOLUTION_NAMES } from "../../lib/format";
import { Chip } from "../../ui/Chip";
import { PriorityTag } from "../../ui/PriorityEye";

/** The labels of a case: priority, security ban, who has it, whether it waits, the verdict. */
export function CaseChips({ row, withPriority = true }: { row: CaseRow; withPriority?: boolean }) {
  const closed = row.status === "CLOSED";
  return (
    <span className="flex flex-wrap items-center gap-1.5">
      {withPriority && !closed ? <PriorityTag priority={row.priority} /> : null}
      {row.securityBan ? <Chip tone="bronze" icon={<Lock aria-hidden className="size-3" />}>Security ban</Chip> : null}
      {closed ? (
        <Chip tone={row.resolution === "JUSTIFIED" ? "p1" : row.resolution === "UNJUSTIFIED" ? "good" : "neutral"}>
          {row.resolution ? RESOLUTION_NAMES[row.resolution] : "Closed"}
        </Chip>
      ) : row.assignee ? (
        <Chip tone="teal" icon={<UserRound aria-hidden className="size-3" />} title={`Taken by ${row.assignee.name}`}>
          {row.assignee.name}
        </Chip>
      ) : (
        <Chip tone="outline">Unassigned</Chip>
      )}
      {row.status === "WAITING" ? (
        <Chip tone="p3" icon={<Clock aria-hidden className="size-3" />}
          title={`Waiting for ${row.waitingFor ?? "something"}${row.waitingUntil ? ` until ${formatDateTime(row.waitingUntil)}` : ""}`}>
          Waiting
        </Chip>
      ) : null}
    </span>
  );
}
