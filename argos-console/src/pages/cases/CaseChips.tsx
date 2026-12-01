import { Clock, Lock, ShieldAlert, UserRound, Waves } from "lucide-react";
import type { CaseRow } from "../../api/types";
import { formatDateTime, RESOLUTION_NAMES } from "../../lib/format";
import { Chip } from "../../ui/Chip";
import { PriorityTag } from "../../ui/PriorityEye";

/** The labels of a case: priority, security ban, who has it, waiting for approval or on hold, the verdict. */
export function CaseChips({ row, withPriority = true }: { row: CaseRow; withPriority?: boolean }) {
  const closed = row.status === "CLOSED";
  return (
    <span className="flex flex-wrap items-center gap-1.5">
      {withPriority && !closed ? <PriorityTag priority={row.priority} /> : null}
      {row.securityBan ? (
        <Chip tone="bronze" icon={<Lock aria-hidden className="size-3" />}
          title="Argos locked the account automatically. It stays locked until someone decides this case.">
          Security ban
        </Chip>
      ) : null}
      {closed ? (
        <Chip tone={row.resolution === "JUSTIFIED" ? "p1" : row.resolution === "UNJUSTIFIED" ? "good" : "neutral"}
          title="The verdict of this case">
          {row.resolution ? RESOLUTION_NAMES[row.resolution] : "Closed"}
        </Chip>
      ) : row.assignee ? (
        <Chip tone="teal" icon={<UserRound aria-hidden className="size-3" />} title={`${row.assignee.name} works on this case`}>
          {row.assignee.name}
        </Chip>
      ) : (
        <Chip tone="outline" title="Nobody works on this case yet">Unassigned</Chip>
      )}
      {row.status === "APPROVAL" ? (
        <Chip tone="bronze" icon={<ShieldAlert aria-hidden className="size-3" />}
          title="A permanent ban waits for a second person, who takes the case and reviews the verdict">
          Waiting for approval
        </Chip>
      ) : null}
      {row.awaitingWave ? (
        <Chip tone="outline" icon={<Waves aria-hidden className="size-3" />}
          title="A verdict waits for the next ban wave">
          Ban wave
        </Chip>
      ) : null}
      {row.status === "WAITING" ? (
        <Chip tone="p3" icon={<Clock aria-hidden className="size-3" />}
          title={`Waiting for ${row.waitingFor ?? "something"}${row.waitingUntil ? `, until ${formatDateTime(row.waitingUntil)}` : ""}`}>
          On hold
        </Chip>
      ) : null}
    </span>
  );
}
