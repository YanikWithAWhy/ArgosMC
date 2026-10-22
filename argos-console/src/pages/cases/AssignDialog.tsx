import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { get, post } from "../../api/client";
import { keys } from "../../api/queries";
import type { Assignee, CaseDetail } from "../../api/types";
import { ErrorNote, Loading, OnlineDot } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";

/** Hands a case to someone of the same or a lower rank, or leaves it unassigned. */
export function AssignDialog({ detail, open, onClose }: { detail: CaseDetail; open: boolean; onClose: () => void }) {
  const client = useQueryClient();
  const id = detail.summary.id;
  const current = detail.summary.assignee?.id ?? null;
  const assignees = useQuery({
    queryKey: ["cases", "assignees", id],
    queryFn: () => get<Assignee[]>(`/cases/${id}/assignees`),
    enabled: open,
  });
  const assign = useMutation({
    mutationFn: (assignee: string | null) => post<CaseDetail>(`/cases/${id}/assign`, { assignee }),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      onClose();
    },
  });

  return (
    <Dialog open={open} onClose={onClose} title={`Assign case #${id}`}
      description="Cases go to staff who work on cases, of your rank or below. Only whoever has the case decides it.">
      {assignees.isPending ? <Loading label="Loading staff…" />
        : assignees.isError ? <ErrorNote error={assignees.error} />
        : (
          <ul className="m-0 flex max-h-[50vh] list-none flex-col gap-1 overflow-y-auto p-0">
            {assignees.data.map((person) => {
              const has = person.id === current;
              return (
                <li key={person.id}>
                  <button type="button" disabled={has || assign.isPending} onClick={() => assign.mutate(person.id)}
                    className={`flex w-full items-center gap-3 rounded-md border px-3 py-2 text-left transition-colors
                      ${has ? "border-teal bg-teal-soft" : "border-line hover:bg-surface-2"} disabled:cursor-default`}>
                    <span className="flex min-w-0 flex-1 flex-col">
                      <span className="flex items-center gap-2">
                        <span className="truncate font-medium" translate="no">{person.name}</span>
                        <OnlineDot online={person.online} />
                      </span>
                      <span className="text-xs text-ink-3">{person.role}</span>
                    </span>
                    <span className="text-[0.8125rem] text-ink-3">
                      {has ? "has this case" : person.openCases === 1 ? "1 open case" : `${person.openCases} open cases`}
                    </span>
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      {assign.isError ? <ErrorNote error={assign.error} /> : null}
      <DialogActions>
        {current ? (
          <Button variant="quiet" pending={assign.isPending} onClick={() => assign.mutate(null)}>Leave unassigned</Button>
        ) : null}
        <Button onClick={onClose}>Cancel</Button>
      </DialogActions>
    </Dialog>
  );
}
