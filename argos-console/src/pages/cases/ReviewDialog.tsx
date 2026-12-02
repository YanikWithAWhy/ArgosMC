import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ShieldCheck, Undo2, type LucideIcon } from "lucide-react";
import { useState, type FormEvent } from "react";
import { post } from "../../api/client";
import { keys } from "../../api/queries";
import type { CaseDetail } from "../../api/types";
import { formatDuration } from "../../lib/format";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Well } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, TextArea } from "../../ui/Field";

type Answer = "approve" | "decline";

const ANSWERS: { value: Answer; label: string; icon: LucideIcon; tone: string; hint: (decider: string) => string }[] = [
  { value: "approve", label: "Approve", icon: ShieldCheck,
    tone: "hover:border-p1 data-[active=true]:border-p1 data-[active=true]:bg-p1-soft",
    hint: (decider) => `The ban is given as ${decider} decided it.` },
  { value: "decline", label: "Decline", icon: Undo2,
    tone: "hover:border-ink-3 data-[active=true]:border-ink-3 data-[active=true]:bg-surface-2",
    hint: (decider) => `The case goes back to ${decider} for a new verdict.` },
];

/**
 * The second look at a verdict that bans permanently, for whoever took the case: what it gives the player and why, and
 * the answer. Approving bans as the decider decided; declining sends the case back to them.
 */
export function ReviewDialog({ detail, open, onClose }: { detail: CaseDetail; open: boolean; onClose: () => void }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [answer, setAnswer] = useState<Answer | null>(null);
  const [reason, setReason] = useState("");
  const id = detail.summary.id;
  const approval = detail.approval;
  const review = useMutation({
    // Approving bans permanently, so it asks for a fresh code.
    mutationFn: () => answer === "approve"
      ? guarded(() => post<CaseDetail>(`/cases/${id}/approval`))
      : post<CaseDetail>(`/cases/${id}/approval/decline`, { reason }),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      onClose();
    },
  });
  if (!approval) {
    return null;
  }
  const decider = approval.requestedBy.name;
  const ready = answer === "approve" || answer === "decline" && reason.trim() !== "";

  function submit(event: FormEvent) {
    event.preventDefault();
    if (ready) {
      review.mutate();
    }
  }

  return (
    <Dialog open={open} onClose={onClose} size="wide" title={`Review the verdict on case #${id}`}
      description={`${decider} wants to ban ${detail.player.name} permanently. A second person has to agree.`}>
      <form onSubmit={submit} className="flex flex-col gap-6">
        <Well title={`${decider}'s verdict gives the player`}>
          <ul className="m-0 flex list-none flex-col gap-1 p-0">
            {approval.punishments.map((item) => (
              <li key={item.kind}>
                <span className="font-semibold">
                  {item.kind === "BAN" && approval.ipBan ? "IP ban" : item.kind === "BAN" ? "Ban" : item.kind === "MUTE"
                    ? "Mute" : "Warning"}
                  {item.kind === "WARN" ? "" : item.seconds === null ? ", permanent" : `, ${formatDuration(item.seconds)}`}
                </span>
                <span className="text-ink-2"> for {item.reasons.join(" and ")}</span>
              </li>
            ))}
          </ul>
          <p className="whitespace-pre-line break-words text-ink-2">{approval.justification}</p>
        </Well>

        <fieldset className="m-0 grid gap-2 border-0 p-0 sm:grid-cols-2">
          <legend className="mb-2 text-[0.8125rem] font-medium">Your answer</legend>
          {ANSWERS.map((option) => {
            const Icon = option.icon;
            return (
              <label key={option.value} data-active={answer === option.value}
                className={`flex cursor-pointer flex-col gap-2 rounded-lg border-2 border-line bg-surface p-4
                  transition-colors has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2
                  has-[:focus-visible]:outline-[var(--focus)] ${option.tone}`}>
                <input type="radio" name="answer" value={option.value} checked={answer === option.value}
                  onChange={() => setAnswer(option.value)} className="sr-only" />
                <Icon aria-hidden className="size-6" />
                <span className="wide text-[1.0625rem] font-semibold">{option.label}</span>
                <span className="text-[0.8125rem] text-ink-2">{option.hint(decider)}</span>
              </label>
            );
          })}
        </fieldset>

        {answer === "decline" ? (
          <Field label="Why not?" hint={`${decider} reads this in the case history and gives a new verdict.`}>
            <TextArea value={reason} onChange={(event) => setReason(event.target.value)} rows={3} required autoFocus />
          </Field>
        ) : null}

        {review.isError && !isStepUpCancelled(review.error) ? <ErrorNote error={review.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button type="submit" variant={answer === "approve" ? "danger" : "primary"} disabled={!ready}
            pending={review.isPending}>
            {answer === "approve" ? "Approve the ban" : answer === "decline" ? `Send back to ${decider}` : "Choose an answer"}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
