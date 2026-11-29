import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Clock, Gavel, Lock, ShieldAlert, TriangleAlert, UserRound, Waves } from "lucide-react";
import { useEffect, useState, type ReactNode } from "react";
import { del, post } from "../../api/client";
import { keys } from "../../api/queries";
import type { Approval, CaseDetail, Resolution, WaveVerdict } from "../../api/types";
import { formatDateTime, formatDuration, RESOLUTION_NAMES } from "../../lib/format";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Meta, Notice, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Field, TextArea } from "../../ui/Field";

/*
 * Everything a case is waiting for, or that limits what can be done with it, in one place right under the case bar:
 * a ban waiting for a second approval, a locked account, a case on hold, who gives the verdict, and the verdict once
 * it is given. Only what applies is shown; the actions themselves are in the case bar.
 */

/** Counts down once a second until the given time. */
export function useSecondsUntil(iso: string | null): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!iso) {
      return;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [iso]);
  return iso ? Math.max(0, Math.floor((new Date(iso).getTime() - now) / 1000)) : 0;
}

/** "4:07" */
export const minutesAndSeconds = (seconds: number) => `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;

export function CaseState({ detail }: { detail: CaseDetail }) {
  const { me, can } = useSession();
  const { summary } = detail;
  const closed = summary.status === "CLOSED";
  const mine = summary.assignee?.id === me.id;
  const notices: ReactNode[] = [];
  if (detail.approval) {
    notices.push(<ApprovalNotice key="approval" caseId={summary.id} approval={detail.approval} />);
  }
  if (detail.wave) {
    notices.push(<WaveNotice key="wave" caseId={summary.id} wave={detail.wave} next={detail.nextBanWave} />);
  }
  if (closed) {
    notices.push(<VerdictNotice key="verdict" detail={detail} />);
  } else {
    if (summary.securityBan) {
      notices.push(
        <Notice key="locked" tone="bronze" icon={<Lock aria-hidden className="text-bronze" />}>
          <p>
            {detail.player.name}'s account is locked by a security ban until this case is decided. Any verdict lifts
            it; a justified one replaces it with the punishment.
          </p>
        </Notice>,
      );
    }
    if (summary.status === "WAITING") {
      notices.push(
        <Notice key="hold" tone="hold" icon={<Clock aria-hidden className="text-p3" />}>
          <p>
            On hold{summary.waitingUntil ? ` until ${formatDateTime(summary.waitingUntil)}` : ""}, waiting for:{" "}
            {summary.waitingFor ?? "something"}. Then the case is back in progress by itself.
          </p>
        </Notice>,
      );
    }
    if (can("cases.decide") && !detail.approval && !detail.wave) {
      const who = summary.assignee && !mine
        ? `${summary.assignee.name} has this case; only they give the verdict.`
          + (detail.actions.takeOver ? " You can take it over." : "")
        : mine && summary.securityBan && !can("cases.decide_security_ban")
          ? "Your role cannot decide cases with a security ban. Give the case back, or assign it to someone who can."
          : null;
      if (who) {
        notices.push(
          <Notice key="who" icon={<UserRound aria-hidden className="text-ink-2" />}>
            <p>{who}</p>
          </Notice>,
        );
      }
    }
  }
  return notices.length === 0 ? null : <div className="flex flex-col gap-2">{notices}</div>;
}

const RESOLUTION_TONES: Record<Resolution, string> = {
  JUSTIFIED: "text-p1",
  UNJUSTIFIED: "text-good",
  UNCLEAR: "text-ink-2",
};

/** A closed case: its verdict, and while it is fresh, how long it can still be changed. */
function VerdictNotice({ detail }: { detail: CaseDetail }) {
  const secondsLeft = useSecondsUntil(detail.correctableUntil);
  const resolution = detail.summary.resolution;
  const decider = detail.decidedBy;
  return (
    <Notice icon={<Gavel aria-hidden className="text-ink-2" />}>
      <p>
        <span className={`font-semibold ${RESOLUTION_TONES[resolution ?? "UNCLEAR"]}`}>
          {resolution ? `Closed as ${RESOLUTION_NAMES[resolution].toLowerCase()}` : "Closed"}
        </span>
        {decider ? ` by ${decider.name}` : ""}
        {detail.summary.decidedAt ? <>, <When at={detail.summary.decidedAt} /></> : null}
      </p>
      {detail.justification ? <p className="whitespace-pre-line break-words text-ink-2">{detail.justification}</p> : null}
      {secondsLeft > 0 ? (
        <Meta>
          {/* The Core sets the time only for a viewer who may change the verdict, the decider or another by the rules. */}
          You can change the verdict for another {minutesAndSeconds(secondsLeft)} min with Change verdict above.
          Changing it takes back the punishments it gave.
        </Meta>
      ) : null}
    </Notice>
  );
}

/** A verdict that bans for good and waits for a second person: who gave it, what it issues, and the answers. */
function ApprovalNotice({ caseId, approval }: { caseId: number; approval: Approval }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [declining, setDeclining] = useState(false);
  const [reason, setReason] = useState("");
  const act = useMutation({
    mutationFn: (action: () => Promise<CaseDetail>) => guarded(action),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(caseId), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
    },
  });
  return (
    <section id="case-approval" aria-label="Second approval">
      <Notice tone="bronze" icon={<ShieldAlert aria-hidden className="text-bronze" />}>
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
        <p className="whitespace-pre-line break-words text-ink-2">{approval.justification}</p>
        {declining ? (
          <div className="w-full max-w-xl">
            <Field label="Why not?">
              <TextArea value={reason} onChange={(event) => setReason(event.target.value)} autoFocus />
            </Field>
          </div>
        ) : null}
        {act.isError && !isStepUpCancelled(act.error) ? <ErrorNote error={act.error} /> : null}
        <div className="flex flex-wrap items-center gap-2">
          {approval.mayApprove && !declining ? (
            <Button size="sm" variant="danger" pending={act.isPending}
              onClick={() => act.mutate(() => post<CaseDetail>(`/cases/${caseId}/approval`))}>Approve the ban</Button>
          ) : null}
          {approval.mayApprove ? (declining ? (
            <>
              <Button size="sm" variant="primary" pending={act.isPending} disabled={!reason.trim()}
                onClick={() => act.mutate(() => post<CaseDetail>(`/cases/${caseId}/approval/decline`, { reason }),
                  { onSuccess: () => setDeclining(false) })}>Decline</Button>
              <Button size="sm" variant="quiet" onClick={() => setDeclining(false)}>Cancel</Button>
            </>
          ) : <Button size="sm" variant="quiet" onClick={() => setDeclining(true)}>Decline…</Button>) : null}
          {approval.mine ? (
            <Button size="sm" variant="quiet" pending={act.isPending}
              onClick={() => act.mutate(() => del<CaseDetail>(`/cases/${caseId}/approval`))}>Withdraw</Button>
          ) : null}
          {!approval.mine && !approval.mayApprove ? (
            <Meta>Another staff member of at least the same rank who can ban permanently has to approve it.</Meta>
          ) : null}
        </div>
      </Notice>
    </section>
  );
}

/**
 * A verdict waiting for the next ban wave: what it will issue, when, and what can be done about it before. Punishing
 * now gives away which cheat was seen, so it carries a warning.
 */
function WaveNotice({ caseId, wave, next }: { caseId: number; wave: WaveVerdict; next: string | null }) {
  const client = useQueryClient();
  const act = useMutation({
    mutationFn: (action: () => Promise<CaseDetail>) => action(),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(caseId), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      void client.invalidateQueries({ queryKey: keys.waves });
    },
  });
  return (
    <section id="case-wave" aria-label="Ban wave">
      <Notice icon={<Waves aria-hidden className="text-teal" />}>
        <p className="font-semibold">
          {wave.mine ? "Your verdict waits for the ban wave" : `${wave.decidedBy.name}'s verdict waits for the ban wave`}
          <span className="font-normal text-ink-2"> · <When at={wave.decidedAt} /></span>
        </p>
        <ul className="m-0 flex list-none flex-col gap-0.5 p-0">
          {wave.punishments.map((item) => (
            <li key={item.kind}>
              <span className="font-medium">{item.kind === "BAN" && wave.ipBan ? "IP ban" : item.kind.toLowerCase()}
                {item.kind === "WARN" ? "" : item.seconds === null ? ", permanent" : `, ${formatDuration(item.seconds)}`}</span>
              <span className="text-ink-2"> for {item.reasons.join(" and ")}</span>
            </li>
          ))}
        </ul>
        <p className="whitespace-pre-line break-words text-ink-2">{wave.justification}</p>
        <Meta>
          {next ? `The next wave runs ${formatDateTime(next)}. Until then the player plays on and sees nothing.`
            : "Ban waves are off now; someone who manages them can carry it out or drop it."}
        </Meta>
        {wave.failure ? (
          <p className="flex items-start gap-2 text-[0.875rem] text-bronze">
            <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
            The last wave left it waiting: {wave.failure}
          </p>
        ) : null}
        {act.isError ? <ErrorNote error={act.error} /> : null}
        <div className="flex flex-wrap items-center gap-2">
          {wave.mayPunishNow ? (
            <Button size="sm" variant="danger" pending={act.isPending}
              icon={<TriangleAlert aria-hidden className="size-4" />}
              title="Punishing now tells the player at once which cheat was seen"
              onClick={() => act.mutate(() => post<CaseDetail>(`/cases/${caseId}/wave/now`))}>Punish now</Button>
          ) : null}
          {wave.mine ? (
            <Button size="sm" variant="quiet" pending={act.isPending}
              onClick={() => act.mutate(() => del<CaseDetail>(`/cases/${caseId}/wave`))}>Withdraw</Button>
          ) : null}
          {wave.mayDrop && !wave.mine ? (
            <Button size="sm" variant="quiet" pending={act.isPending}
              onClick={() => act.mutate(() => post<CaseDetail>(`/cases/${caseId}/wave/drop`))}>Drop</Button>
          ) : null}
        </div>
      </Notice>
    </section>
  );
}
