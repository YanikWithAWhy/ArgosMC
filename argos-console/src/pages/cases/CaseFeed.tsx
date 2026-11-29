import type { CaseDetail, CaseEvent, Note } from "../../api/types";
import { formatSeconds } from "../../lib/format";
import { EmptyLine, Meta, When } from "../../ui/bits";
import { NoteForm } from "../players/Notes";
import { describe } from "./CaseHistory";

type Entry = { kind: "event"; at: string; event: CaseEvent } | { kind: "note"; at: string; note: Note };

/**
 * What happened to the case and what the team wrote about it, in one stream, oldest first. Steps of the case are
 * small lines; notes stand out, since people wrote them for each other. A new note goes below.
 */
export function CaseFeed({ detail }: { detail: CaseDetail }) {
  const entries: Entry[] = [
    ...detail.events.map((event) => ({ kind: "event" as const, at: event.at, event })),
    ...detail.notes.map((note) => ({ kind: "note" as const, at: note.createdAt, note })),
  ].sort((a, b) => Date.parse(a.at) - Date.parse(b.at));
  return (
    <div className="flex max-w-[72ch] flex-col gap-6">
      {entries.length === 0 ? <EmptyLine>Nothing has happened to this case yet.</EmptyLine> : (
        <ol aria-label="History and notes, oldest first"
          className="m-0 flex list-none flex-col gap-4 border-l border-line p-0 pl-5">
          {entries.map((entry) => entry.kind === "event" ? (
            <li key={`event-${entry.event.id}`} className="relative flex flex-col gap-0.5">
              <span aria-hidden className="absolute -left-[1.55rem] top-2 size-2 rounded-full bg-line-strong" />
              <p>{describe(entry.event)}</p>
              <Meta><When at={entry.at} /></Meta>
            </li>
          ) : (
            <li key={`note-${entry.note.id}`} className="relative">
              <span aria-hidden className="absolute -left-[1.6rem] top-3 size-2.5 rounded-full bg-teal" />
              <div className="flex flex-col gap-1 rounded-md border border-line bg-surface-2 px-3 py-2.5">
                <p className="whitespace-pre-line break-words">{entry.note.body}</p>
                <Meta>
                  {entry.note.moment ? <>Mark at {formatSeconds(entry.note.moment)} by </> : "Note by "}
                  {entry.note.author.name}, <When at={entry.at} />
                </Meta>
              </div>
            </li>
          ))}
        </ol>
      )}
      <NoteForm playerId={detail.player.id} caseId={detail.summary.id} />
    </div>
  );
}
