import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { post } from "../../api/client";
import { keys } from "../../api/queries";
import type { Note } from "../../api/types";
import { formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { EmptyLine, ErrorNote, Item, ItemList, Meta, Section, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Field, TextArea } from "../../ui/Field";

/** Staff notes on a player. Written in a case, they belong to that case too. */
export function Notes({ playerId, caseId, notes, closed }: {
  playerId: string;
  caseId?: number;
  notes: Note[];
  closed: boolean;
}) {
  return (
    <Section title="Notes" count={notes.length} id={caseId ? "case-notes" : "player-notes"}>
      {notes.length === 0 ? <EmptyLine>No notes yet.</EmptyLine> : (
        <ItemList>
          {notes.map((note) => (
            <Item key={note.id}>
              <p className="whitespace-pre-line break-words">{note.body}</p>
              <Meta>
                {note.moment ? <>Mark at {formatDateTime(note.moment)} by </> : null}
                {note.author.name}, <When at={note.createdAt} />
                {!caseId && note.caseId ? <> in <Link to={`/cases/${note.caseId}`} className="link">case #{note.caseId}</Link></> : null}
              </Meta>
            </Item>
          ))}
        </ItemList>
      )}
      {closed ? null : <NoteForm playerId={playerId} caseId={caseId} />}
    </Section>
  );
}

/** Writes a note on the player, or in a case, which then belongs to the player too. Only for staff who work cases. */
export function NoteForm({ playerId, caseId }: { playerId: string; caseId?: number }) {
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

  if (!can("notes.write")) {
    return null;
  }
  return (
    <form onSubmit={submit} className="flex flex-col gap-2">
      <Field label="Add a note" hint="Only staff see notes, never the player.">
        <TextArea value={body} onChange={(event) => setBody(event.target.value)} rows={2} maxLength={4000} />
      </Field>
      {add.isError ? <ErrorNote error={add.error} /> : null}
      <div>
        <Button size="sm" type="submit" pending={add.isPending} disabled={!body.trim()}>Save note</Button>
      </div>
    </form>
  );
}
