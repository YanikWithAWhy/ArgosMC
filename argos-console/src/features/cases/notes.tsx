import { Bookmark } from "lucide-react";
import { useState } from "react";
import type { Note } from "../../core/contract";
import { useAction } from "../../core/query";
import { useSession } from "../../core/session";
import { send } from "../../core/http";
import { Ago, When } from "../../core/time";
import { Button } from "../../kit/button";
import { Field, TextArea } from "../../kit/field";
import { Linked, PlayerLink } from "../../kit/marks";
import { m, settle } from "../../kit/motion";
import { Empty } from "../../kit/state";

/** Notes of the staff; new ones go to `path`, a case or a player. */
export function Notes({ notes, path, refresh }: { notes: Note[]; path: string; refresh: string[] }) {
  const { may } = useSession();
  const [text, setText] = useState("");
  const add = useAction(() => send<Note>(path, { body: text.trim(), moment: null }), {
    done: "Note added", refresh, then: () => setText(""),
  });
  return (
    <div className="stack gap-4">
      {may("notes.write") ? (
        <form className="stack gap-2" onSubmit={(event) => {
          event.preventDefault();
          if (text.trim() && !add.isPending) {
            add.mutate();
          }
        }}>
          <Field label="New note" aside={text.length > 3500 ? `${text.length}/4000` : undefined}>
            <TextArea value={text} onChange={setText} rows={2} maxLength={4000} placeholder="What should others know? Only staff read this." />
          </Field>
          <div><Button type="submit" busy={add.isPending} disabled={!text.trim()}>Add note</Button></div>
        </form>
      ) : null}
      {notes.length ? (
        <ul className="stack gap-4">
          {notes.map((note) => (
            <m.li key={note.id} layout="position" initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} transition={settle}>
              <PlayerLink person={note.author} /> <span className="muted"><Ago at={note.createdAt} /></span>{" "}
              {note.moment ? <span className="mark muted"><Bookmark size={14} aria-hidden /><span>marks <When at={note.moment} /></span></span> : null}
              <p className="prose"><Linked text={note.body} /></p>
            </m.li>
          ))}
        </ul>
      ) : <Empty title="No notes yet" />}
    </div>
  );
}
