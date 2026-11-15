import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { del, post } from "../../api/client";
import { keys } from "../../api/queries";
import type { CaseDetail } from "../../api/types";
import { formatDuration } from "../../lib/format";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Field, TextArea } from "../../ui/Field";

/** A verdict that bans for good and waits for a second person: who gave it, what it issues, and the buttons. */
export function ApprovalPanel({ detail }: { detail: CaseDetail }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [declining, setDeclining] = useState(false);
  const [reason, setReason] = useState("");
  const approval = detail.approval;
  const id = detail.summary.id;
  const act = useMutation({
    mutationFn: (action: () => Promise<CaseDetail>) => guarded(action),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
    },
  });
  if (!approval) {
    return null;
  }
  return (
    <section aria-label="Second approval" className="flex flex-col gap-3 rounded-lg border border-bronze/60 bg-bronze-soft p-4">
      <p className="font-semibold">
        {approval.mine ? "Your verdict waits for a second approval" : `${approval.requestedBy.name} wants to ban for good`}
        <span className="font-normal text-ink-2"> · <When at={approval.requestedAt} /></span>
      </p>
      <ul className="m-0 flex list-none flex-col gap-0.5 p-0">
        {approval.punishments.map((item) => (
          <li key={item.kind}>
            <span className="font-medium">{item.kind === "BAN" && approval.ipBan ? "IP ban" : item.kind.toLowerCase()}
              {item.kind === "WARN" ? "" : item.seconds === null ? ", permanent" : `, ${formatDuration(item.seconds)}`}</span>
            <span className="text-ink-2"> for {item.reasons.join(" and ")}</span>
          </li>
        ))}
      </ul>
      <p className="whitespace-pre-line text-ink-2">{approval.justification}</p>
      {declining ? (
        <Field label="Why not?">
          <TextArea value={reason} onChange={(event) => setReason(event.target.value)} autoFocus />
        </Field>
      ) : null}
      {act.isError && !isStepUpCancelled(act.error) ? <ErrorNote error={act.error} /> : null}
      <div className="flex flex-wrap gap-2">
        {approval.mayApprove && !declining ? (
          <Button size="sm" variant="danger" pending={act.isPending}
            onClick={() => act.mutate(() => post<CaseDetail>(`/cases/${id}/approval`))}>Approve the ban</Button>
        ) : null}
        {approval.mayApprove ? (declining ? (
          <>
            <Button size="sm" variant="primary" pending={act.isPending} disabled={!reason.trim()}
              onClick={() => act.mutate(() => post<CaseDetail>(`/cases/${id}/approval/decline`, { reason }),
                { onSuccess: () => setDeclining(false) })}>Decline</Button>
            <Button size="sm" variant="quiet" onClick={() => setDeclining(false)}>Cancel</Button>
          </>
        ) : <Button size="sm" variant="quiet" onClick={() => setDeclining(true)}>Decline…</Button>) : null}
        {approval.mine ? (
          <Button size="sm" variant="quiet" pending={act.isPending}
            onClick={() => act.mutate(() => del<CaseDetail>(`/cases/${id}/approval`))}>Withdraw</Button>
        ) : null}
        {!approval.mine && !approval.mayApprove ? (
          <p className="text-[0.8125rem] text-ink-2">Another staff member of at least the same rank who can ban
            permanently has to approve it.</p>
        ) : null}
      </div>
    </section>
  );
}
