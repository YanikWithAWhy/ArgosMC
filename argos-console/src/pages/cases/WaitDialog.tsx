import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { post } from "../../api/client";
import { keys } from "../../api/queries";
import type { CaseDetail } from "../../api/types";
import { ErrorNote } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input } from "../../ui/Field";

const CHOICES: { label: string; hours: number }[] = [
  { label: "1 hour", hours: 1 },
  { label: "6 hours", hours: 6 },
  { label: "1 day", hours: 24 },
  { label: "3 days", hours: 72 },
  { label: "1 week", hours: 168 },
];

/** Parks a case: what it waits for and until when. Afterwards it is back in progress by itself. */
export function WaitDialog({ caseId, open, onClose }: { caseId: number; open: boolean; onClose: () => void }) {
  const client = useQueryClient();
  const [waitingFor, setWaitingFor] = useState("");
  const [hours, setHours] = useState(24);
  const save = useMutation({
    mutationFn: () => post<CaseDetail>(`/cases/${caseId}/waiting`, {
      waitingFor,
      until: new Date(Date.now() + hours * 3_600_000).toISOString(),
    }),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(caseId), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      setWaitingFor("");
      onClose();
    },
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    save.mutate();
  }

  return (
    <Dialog open={open} onClose={onClose} title="Put the case on hold"
      description="Give the reason for the hold. When the time is up, the case goes back to in progress either way.">
      <form onSubmit={submit} className="flex flex-col gap-5">
        <Field label="Waiting for" hint="For example: a recording from the reporter, or the player’s statement.">
          <Input name="waiting-for" value={waitingFor} onChange={(event) => setWaitingFor(event.target.value)}
            maxLength={200} autoComplete="off" required autoFocus />
        </Field>
        <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
          <legend className="mb-1 text-[0.8125rem] font-medium">For at most</legend>
          <div className="flex flex-wrap gap-2">
            {CHOICES.map((choice) => (
              <label key={choice.hours} className={`cursor-pointer rounded-full border px-3 py-1.5 text-[0.875rem]
                transition-colors has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-[var(--focus)]
                ${hours === choice.hours ? "border-teal bg-teal-soft text-teal" : "border-line hover:bg-surface-2"}`}>
                <input type="radio" name="wait-hours" className="sr-only" checked={hours === choice.hours}
                  onChange={() => setHours(choice.hours)} />
                {choice.label}
              </label>
            ))}
          </div>
        </fieldset>
        {save.isError ? <ErrorNote error={save.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={save.isPending} disabled={!waitingFor.trim()}>
            Put on hold
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
