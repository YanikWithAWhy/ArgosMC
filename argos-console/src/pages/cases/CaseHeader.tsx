import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Bell, BellOff, ChevronLeft, ChevronRight, Gavel, ShieldAlert, ShieldCheck, UserRoundPlus } from "lucide-react";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useNavigate } from "react-router";
import { del, post, put } from "../../api/client";
import { keys, useCaseList } from "../../api/queries";
import type { CaseDetail } from "../../api/types";
import { useHeightVar } from "../../lib/useHeightVar";
import { useSession } from "../../session/session";
import { ErrorNote, OnlineDot } from "../../ui/bits";
import { Button, buttonClass } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { PriorityEye } from "../../ui/PriorityEye";
import { AssignDialog } from "./AssignDialog";
import { CaseChips } from "./CaseChips";
import { CaseDrawer } from "./CaseDrawer";
import type { Back } from "./CaseSidebar";
import { useSecondsUntil } from "./CaseState";
import { ReviewDialog } from "./ReviewDialog";
import { VerdictDialog } from "./VerdictPanel";
import { WaitDialog } from "./WaitDialog";

/**
 * The bar of a case, which stays at the top while the evidence scrolls: the case list and the neighbours in the
 * queue (also on J and K), who the case is about, and what can be done with it, with the next step as the one
 * strong button.
 */
export function CaseHeader({ id, detail, back }: { id: number; detail: CaseDetail | undefined; back: Back }) {
  const bar = useRef<HTMLDivElement>(null);
  useHeightVar(bar, "--case-bar-height");
  return (
    <div ref={bar} className="z-20 border-b border-line bg-surface/95 backdrop-blur md:sticky
      md:top-[var(--top-bar-height,0px)]">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-2.5 lg:px-8">
        <Neighbours id={id} />
        {detail ? (
          <>
            <div className="flex min-w-0 flex-1 basis-[18rem] items-center gap-3">
              <PriorityEye score={detail.summary.score} priority={detail.summary.priority} size={40} />
              <div className="flex min-w-0 flex-col gap-1">
                <div className="flex flex-wrap items-baseline gap-x-2.5 gap-y-0.5">
                  <h1 className="break-all text-[1.25rem]" translate="no">
                    <Link to={`/players/${detail.player.id}`} state={back} className="no-underline hover:underline">
                      {detail.player.name}
                    </Link>
                  </h1>
                  <span className="text-[0.8125rem] text-ink-3">Case #{detail.summary.id}</span>
                  <OnlineDot online={detail.player.online} />
                </div>
                <CaseChips row={detail.summary} />
              </div>
            </div>
            <CaseActions detail={detail} />
          </>
        ) : null}
      </div>
    </div>
  );
}

/** The case list in a drawer, and the previous and next case of the open queue. */
function Neighbours({ id }: { id: number }) {
  const navigate = useNavigate();
  const queue = useCaseList("open", "", "", 0);
  const items = queue.data?.items ?? [];
  const index = items.findIndex((row) => row.id === id);
  const previous = index > 0 ? items[index - 1] : undefined;
  const next = index >= 0 ? items[index + 1] : items[0];

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      const target = event.target as HTMLElement;
      if (event.altKey || event.ctrlKey || event.metaKey || target.closest("input, textarea, select, dialog, [contenteditable]")) {
        return;
      }
      const goal = event.key === "j" ? next : event.key === "k" ? previous : undefined;
      if (goal) {
        navigate(`/cases/${goal.id}`);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [next, previous, navigate]);

  return (
    <nav aria-label="Case navigation" className="flex items-center gap-1">
      <CaseDrawer />
      <NeighbourLink id={previous?.id} label="Previous open case (K)">
        <ChevronLeft aria-hidden className="size-4" />
      </NeighbourLink>
      <NeighbourLink id={next?.id} label="Next open case (J)">
        <ChevronRight aria-hidden className="size-4" />
      </NeighbourLink>
    </nav>
  );
}

function NeighbourLink({ id, label, children }: { id: number | undefined; label: string; children: ReactNode }) {
  return id === undefined ? (
    <span aria-disabled="true" aria-label={label} title={label}
      className={`${buttonClass("quiet", "sm")} cursor-default opacity-55 hover:bg-transparent`}>
      {children}
    </span>
  ) : (
    <Link to={`/cases/${id}`} aria-label={label} title={label} className={buttonClass("quiet", "sm")}>{children}</Link>
  );
}

/**
 * Taking a case, handing it on, parking it, and deciding it. The strong button is always the next step: take the
 * case, give the verdict, or change it while that is still possible. Why someone cannot decide is said in the
 * notices under the bar, not here.
 */
function CaseActions({ detail }: { detail: CaseDetail }) {
  const { me } = useSession();
  const client = useQueryClient();
  const [deciding, setDeciding] = useState(false);
  const [reviewing, setReviewing] = useState(false);
  const [sentForApproval, setSentForApproval] = useState(false);
  const [waiting, setWaiting] = useState(false);
  const [assigning, setAssigning] = useState(false);
  const { summary, actions } = detail;
  const id = summary.id;
  const closed = summary.status === "CLOSED";
  const secondsLeft = useSecondsUntil(closed ? detail.correctableUntil : null);
  const update = (updated: CaseDetail) => {
    client.setQueryData(keys.case(id), updated);
    void client.invalidateQueries({ queryKey: keys.cases });
  };
  const assign = useMutation({
    mutationFn: (assignee: string | null) => post<CaseDetail>(`/cases/${id}/assign`, { assignee }),
    onSuccess: update,
  });
  const resume = useMutation({ mutationFn: () => post<CaseDetail>(`/cases/${id}/resume`), onSuccess: update });
  const follow = useMutation({
    mutationFn: (on: boolean) => on ? put<CaseDetail>(`/cases/${id}/follow`, {}) : del<CaseDetail>(`/cases/${id}/follow`),
    onSuccess: update,
  });
  const reopen = useMutation({ mutationFn: () => post<CaseDetail>(`/cases/${id}/reopen`), onSuccess: update });
  const mayAssign = actions.assign;
  const awaitingApproval = detail.approval !== null || summary.awaitingApproval || detail.wave !== null
    || summary.awaitingWave;

  let next: ReactNode = null;
  if (closed) {
    if (secondsLeft > 0) {
      next = <Button size="sm" variant="primary" pending={reopen.isPending} onClick={() => reopen.mutate()}>Change verdict</Button>;
    }
  } else if (summary.status === "APPROVAL") {
    // The verdict waits for a second person: one who may approve takes the case, then reviews the verdict.
    if (actions.review) {
      next = (
        <Button size="sm" variant="primary" icon={<ShieldCheck aria-hidden className="size-4" />}
          onClick={() => setReviewing(true)}>Review verdict</Button>
      );
    } else if (actions.take) {
      next = <Button size="sm" variant="primary" pending={assign.isPending} onClick={() => assign.mutate(me.id)}>Take case</Button>;
    } else if (actions.takeOver && summary.assignee) {
      next = (
        <Button size="sm" variant="primary" pending={assign.isPending} onClick={() => assign.mutate(me.id)}>
          Take over from {summary.assignee.name}
        </Button>
      );
    }
  } else if (!awaitingApproval) {
    if (actions.decide) {
      next = (
        <Button size="sm" variant="primary" icon={<Gavel aria-hidden className="size-4" />}
          onClick={() => setDeciding(true)}>Give verdict</Button>
      );
    } else if (actions.take) {
      next = <Button size="sm" variant="primary" pending={assign.isPending} onClick={() => assign.mutate(me.id)}>Take case</Button>;
    } else if (actions.takeOver && summary.assignee) {
      next = (
        <Button size="sm" variant="primary" pending={assign.isPending} onClick={() => assign.mutate(me.id)}>
          Take over from {summary.assignee.name}
        </Button>
      );
    }
  }
  const sent = (
    <Dialog open={sentForApproval} onClose={() => setSentForApproval(false)} title="Waiting for approval">
      <div className="flex flex-col gap-4">
        <p className="flex items-start gap-2.5">
          <ShieldAlert aria-hidden className="mt-0.5 size-5 shrink-0 text-bronze" />
          <span>
            A permanent ban needs a second person, so nothing is issued yet. The case now waits for someone of at least
            your rank who may ban permanently: they take it and review your verdict. Until then you can withdraw it.
          </span>
        </p>
        <DialogActions>
          <Button variant="primary" onClick={() => setSentForApproval(false)}>OK</Button>
        </DialogActions>
      </div>
    </Dialog>
  );
  // Anyone who reads the case can follow it; its news then comes to the bell.
  const following = (
    <Button size="sm" variant="quiet" pending={follow.isPending} onClick={() => follow.mutate(!detail.following)}
      title={detail.following ? "News about this case comes to your bell. Click to stop."
        : "Get news about this case in your bell: reports, notes, the verdict"}
      icon={detail.following ? <BellOff aria-hidden className="size-4" /> : <Bell aria-hidden className="size-4" />}>
      {detail.following ? "Unfollow" : "Follow"}
    </Button>
  );
  if (!next && !actions.giveBack && !mayAssign && !actions.hold) {
    return (
      <div className="flex w-full flex-col items-start gap-2 sm:ml-auto sm:w-auto sm:items-end">
        <div className="flex flex-wrap items-center gap-1.5 sm:justify-end">{following}</div>
        {sent}
      </div>
    );
  }
  const error = assign.error ?? resume.error ?? reopen.error;
  return (
    <div className="flex w-full flex-col items-start gap-2 sm:ml-auto sm:w-auto sm:items-end">
      <div className="flex flex-wrap items-center gap-1.5 sm:justify-end">
        {following}
        {closed ? null : (
          <>
            {actions.giveBack ? (
              <Button size="sm" variant="quiet" pending={assign.isPending} onClick={() => assign.mutate(null)}>Give back</Button>
            ) : null}
            {mayAssign ? (
              <Button size="sm" variant="quiet" icon={<UserRoundPlus aria-hidden className="size-4" />}
                onClick={() => setAssigning(true)}>Assign to…</Button>
            ) : null}
            {!actions.hold ? null : summary.status === "WAITING" ? (
              <Button size="sm" variant="quiet" pending={resume.isPending} onClick={() => resume.mutate()}>Take off hold</Button>
            ) : (
              <Button size="sm" variant="quiet" onClick={() => setWaiting(true)}>Put on hold</Button>
            )}
          </>
        )}
        {next}
      </div>
      {error ? <ErrorNote error={error} /> : null}
      <VerdictDialog detail={detail} open={deciding} onClose={() => setDeciding(false)}
        onAwaitingApproval={() => setSentForApproval(true)} />
      {actions.review ? <ReviewDialog detail={detail} open={reviewing} onClose={() => setReviewing(false)} /> : null}
      {sent}
      <WaitDialog caseId={id} open={waiting} onClose={() => setWaiting(false)} />
      {mayAssign ? <AssignDialog detail={detail} open={assigning} onClose={() => setAssigning(false)} /> : null}
    </div>
  );
}
