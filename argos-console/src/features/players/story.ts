import type { TimelineEntry } from "../../core/contract";
import { dayName } from "../../core/time";
import { text } from "../../core/words";

/*
 * Turns the flat list of events into what a person would tell: they came online, were on this server and then on that
 * one, and did these things there. Times are milliseconds.
 */

/** Time on one server. */
export interface Stay {
  server: string;
  from: number;
  to: number;
}

export interface Visit {
  from: number;
  to: number;
  /** Still online. */
  open: boolean;
  via: string | null;
  brand: string | null;
  stays: Stay[];
}

/** All visits, oldest first. The entries are the Core's, newest first. */
export function visitsOf(entries: TimelineEntry[], now: number): Visit[] {
  const visits: Visit[] = [];
  const moves: Stay[] = [];
  for (const entry of entries.toReversed()) {
    const from = Date.parse(entry.at);
    if (entry.kind === "session") {
      const before = visits.at(-1);
      // A visit whose end got lost ends at the latest when the next one starts.
      if (before && before.to > from) {
        before.to = from;
        before.open = false;
      }
      const ended = text(entry.data.endedAt);
      visits.push({
        from, to: ended ? Date.parse(ended) : Math.max(now, from), open: !ended,
        via: text(entry.data.via), brand: text(entry.data.brand), stays: [],
      });
    } else if (entry.kind === "switch") {
      const server = text(entry.data.server);
      if (server) {
        moves.push({ server, from, to: from });
      }
    }
  }
  for (const move of moves) {
    const visit = at(visits, move.from);
    if (visit) {
      const before = visit.stays.at(-1);
      if (before) {
        before.to = move.from;
      }
      visit.stays.push({ ...move, to: visit.to });
    }
  }
  return visits;
}

function at<T extends { from: number; to: number }>(stretches: T[], moment: number): T | null {
  return stretches.findLast(({ from, to }) => from <= moment && moment <= to) ?? null;
}

/** One line of the story: an event, or the same one several times in a row. */
export interface Happening {
  key: string;
  /** In the order they are read. */
  entries: [TimelineEntry, ...TimelineEntry[]];
}

export interface Part {
  stay: Stay | null;
  happenings: Happening[];
}

export interface Chapter {
  key: string;
  /** Null for what happened while the player was not online. */
  visit: Visit | null;
  at: number;
  parts: Part[];
}

/** What makes two events the same one again; null for those that always stand alone. */
function sameness({ kind, title, detail, data }: TimelineEntry): string | null {
  switch (kind) {
    case "flag": return `flag ${text(data.source)} ${text(data.check)} ${data.silent === true}`;
    case "chat":
    case "command": return `${kind} ${detail}`;
    case "kill":
    case "game": return `${kind} ${title}`;
    case "filtered": return `${kind} ${title} ${detail}`;
    default: return null;
  }
}

/** The events as chapters, in the order they come in. Joining and changing servers become headings. */
export function storyOf(entries: TimelineEntry[], visits: Visit[]): Chapter[] {
  const chapters: Chapter[] = [];
  let last: string | null = null;
  for (const entry of entries) {
    const moment = Date.parse(entry.at);
    const visit = at(visits, moment);
    // Time offline is told by day, and apart from what came before and after the visit in between.
    const key = visit ? `visit-${visit.from}` : `away-${dayName(moment)}-${visits.findLast(({ to }) => to < moment)?.from ?? 0}`;
    let chapter = chapters.at(-1);
    if (chapter?.key !== key) {
      chapter = { key, visit, at: moment, parts: [] };
      chapters.push(chapter);
      last = null;
    }
    if (entry.kind === "session") {
      continue;
    }
    const stay = visit ? at(visit.stays, moment) : null;
    let part = chapter.parts.at(-1);
    if (!part || part.stay !== stay) {
      part = { stay, happenings: [] };
      chapter.parts.push(part);
      last = null;
    }
    if (entry.kind === "switch") {
      continue;
    }
    const same = sameness(entry);
    const before = part.happenings.at(-1);
    if (same !== null && same === last && before) {
      before.entries.push(entry);
    } else {
      part.happenings.push({ key: [entry.at, entry.kind, text(entry.data.id), entry.title, entry.detail].join(" "), entries: [entry] });
    }
    last = same;
  }
  return chapters;
}
