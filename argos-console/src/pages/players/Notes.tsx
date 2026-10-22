import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { post } from "../../api/client";
import { keys } from "../../api/queries";
import type { Note } from "../../api/types";
import { useSession } from "../../session/session";
import { ErrorNote, Section, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Field, TextArea } from "../../ui/Field";

/** Staff notes on a player. Written in a case, they belong to that case too. */
export function Notes({ playerId, caseId, notes, closed }: {
  playerId: string;
  caseId?: number;
  notes: Note[];
  closed: boolean;
}) {
  const { can } = useSession();
  const client = useQueryClient();
  const [body, setBody] = useState("");
  const add = useMutation({
    mutationFn: () => post<Note>(caseId ? `/cases/${caseId}/notes` : `/players/${playerId}/notes`, { body }),
    onSuccess: () => {
      setBody("");
      void client.invalidateQueries({ queryKey: caseId ? keys.case(caseId) : keys.player(playerId) });
    },
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    if (body.trim()) {
      add.mutate();
    }
  }

  return (
    <Section title="Notes" id={caseId ? "case-notes" : "player-notes"}>
      {notes.length === 0 ? <p className="text-ink-2">No notes yet.</p> : (
        <ul className="m-0 flex list-none flex-col gap-3 p-0">
          {notes.map((note) => (
            <li key={note.id} className="flex flex-col gap-0.5">
              <p className="whitespace-pre-line break-words">{note.body}</p>
              <p className="text-[0.8125rem] text-ink-3">
                {note.author.name}, <When at={note.createdAt} />
                {!caseId && note.caseId ? <> in <Link to={`/cases/${note.caseId}`} className="link">case #{note.caseId}</Link></> : null}
              </p>
            </li>
          ))}
        </ul>
      )}
      {can("cases.work") && !closed ? (
        <form onSubmit={submit} className="flex flex-col gap-2">
          <Field label="Add a note" hint="Only staff see notes.">
            <TextArea value={body} onChange={(event) => setBody(event.target.value)} rows={2} maxLength={4000} />
          </Field>
          {add.isError ? <ErrorNote error={add.error} /> : null}
          <div>
            <Button size="sm" type="submit" pending={add.isPending} disabled={!body.trim()}>Save note</Button>
          </div>
        </form>
      ) : null}
    </Section>
  );
}
