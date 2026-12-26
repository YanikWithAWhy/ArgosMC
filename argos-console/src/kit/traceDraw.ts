import type { TimelineEntry } from "../core/contract";
import { laneOf, toneOf, weightOf, type Tone } from "./lanes";

/* The arithmetic of the diagram, without any drawing in it. Times are milliseconds, places are pixels. */

/** Two moments. */
export type Stretch = readonly [number, number];

/** Time online, and on which servers. */
export interface Presence {
  from: number;
  to: number;
  stays: { server: string; from: number; to: number }[];
}

const SECOND = 1000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
export const DAY = 24 * HOUR;

/** Closer than this there is nothing more to see. */
const CLOSEST = MINUTE;

/** Moves a stretch as little as it takes to lie within the widest one. */
function held(from: number, to: number, [first, last]: Stretch): Stretch {
  const by = from < first ? first - from : to > last ? last - to : 0;
  return [Math.max(first, Math.round(from + by)), Math.min(last, Math.round(to + by))];
}

/** Makes a stretch `factor` times as long. The moment at `part` of it, from 0 to 1, stays where it is. */
export function zoomed([from, to]: Stretch, factor: number, part: number, widest: Stretch): Stretch {
  const length = Math.min(widest[1] - widest[0], Math.max(CLOSEST, (to - from) * factor));
  const at = from + (to - from) * part;
  return held(at - length * part, at + length * (1 - part), widest);
}

/** Moves a stretch by a part of its own length, to the past when it is negative. */
export function moved([from, to]: Stretch, by: number, widest: Stretch): Stretch {
  return held(from + (to - from) * by, to + (to - from) * by, widest);
}

export const isClosest = ([from, to]: Stretch) => to - from <= CLOSEST;

/** On the way from one stretch to another. Its length changes by the same factor all the way, which looks even. */
export function between(from: Stretch, to: Stretch, part: number): Stretch {
  if (part >= 1) {
    return to;
  }
  const before = from[1] - from[0];
  const after = to[1] - to[0];
  const done = Math.abs(before - after) < 1 ? part : (before - before * (after / before) ** part) / (before - after);
  return [from[0] + (to[0] - from[0]) * done, from[1] + (to[1] - from[1]) * done];
}

/** Lengths one column can stand for. */
const STEPS = [
  SECOND, 5 * SECOND, 15 * SECOND, 30 * SECOND, MINUTE, 2 * MINUTE, 5 * MINUTE, 10 * MINUTE, 15 * MINUTE, 30 * MINUTE,
  HOUR, 2 * HOUR, 3 * HOUR, 6 * HOUR, 12 * HOUR, DAY, 2 * DAY, 7 * DAY, 14 * DAY, 28 * DAY, 91 * DAY, 364 * DAY,
];
const NARROWEST = 9;
const TICKS = [
  MINUTE, 5 * MINUTE, 15 * MINUTE, 30 * MINUTE, HOUR, 3 * HOUR, 6 * HOUR, 12 * HOUR, DAY, 2 * DAY, 7 * DAY, 14 * DAY, 28 * DAY, 91 * DAY, 364 * DAY,
];

/** Whole hours and days are those of the viewer's own time zone, and weeks start on a Monday. */
const shiftOf = (from: number, step: number) => new Date(from).getTimezoneOffset() * MINUTE + (step % (7 * DAY) === 0 ? 4 * DAY : 0);

/** Moments for the axis. */
export function ticksOf([from, to]: Stretch, width: number): number[] {
  const step = TICKS.find((one) => (to - from) / one <= Math.max(2, width / 110)) ?? TICKS.at(-1)!;
  const shift = shiftOf(from, step);
  const found: number[] = [];
  for (let at = Math.ceil((from - shift) / step) * step + shift; at < to; at += step) {
    found.push(at);
  }
  return found;
}

/** What one column stands for. */
export interface Bin {
  from: number;
  to: number;
  loud: number;
  silent: number;
  talk: number;
  game: number;
  entries: TimelineEntry[];
}

/** Something that matters by itself, or several of them too close together to stand apart. */
export interface Pin {
  x: number;
  from: number;
  to: number;
  /** The one that matters most. */
  lead: TimelineEntry;
  entries: TimelineEntry[];
}

const PIN_GAP = 28;
const PIN_EDGE = 13;
const TONES: Tone[] = ["soft", "ink", "medium", "high", "critical"];
const rank = (entry: TimelineEntry) => TONES.indexOf(toneOf(entry));

/** What is shown as a sign of its own instead of being counted in a column. */
export function isSign({ kind }: TimelineEntry): boolean {
  const lane = laneOf(kind);
  return lane === "reports" || lane === "staff" || kind === "filtered";
}

export function gather(entries: TimelineEntry[], [from, to]: Stretch, width: number) {
  const step = STEPS.find((one) => (width * one) / (to - from) >= NARROWEST) ?? STEPS.at(-1)!;
  const shift = shiftOf(from, step);
  const startOf = (at: number) => Math.floor((at - shift) / step) * step + shift;
  const place = (at: number) => ((at - from) / (to - from)) * width;
  const bins = new Map<number, Bin>();
  const pins: Pin[] = [];
  // The Core sends the newest first; signs are set from the left.
  for (let index = entries.length - 1; index >= 0; index--) {
    const entry = entries[index]!;
    const at = Date.parse(entry.at);
    const lane = laneOf(entry.kind);
    if (at < from || at > to || lane === "online") {
      continue;
    }
    const start = startOf(at);
    let bin = bins.get(start);
    if (!bin) {
      bin = { from: start, to: start + step, loud: 0, silent: 0, talk: 0, game: 0, entries: [] };
      bins.set(start, bin);
    }
    bin.entries.push(entry);
    if (isSign(entry)) {
      const x = Math.min(width - PIN_EDGE, Math.max(PIN_EDGE, place(at)));
      const before = pins.at(-1);
      if (before && x - before.x < PIN_GAP) {
        before.entries.push(entry);
        before.to = at;
        if (rank(entry) > rank(before.lead)) {
          before.lead = entry;
        }
      } else {
        pins.push({ x, from: at, to: at, lead: entry, entries: [entry] });
      }
    } else if (lane === "anticheat") {
      bin[entry.data.silent === true ? "silent" : "loud"] += weightOf(entry);
    } else if (lane === "talk" || lane === "game") {
      bin[lane] += 1;
    }
  }
  return { step, startOf, bins, pins };
}

const GAP = 2;
const ROUND = 3;

/** Columns of two parts on top of each other, as one path per part, and the highest of them. */
export function stack(bins: Iterable<Bin>, [from, to]: Stretch, width: number, height: number, partsOf: (bin: Bin) => readonly [number, number]) {
  const place = (at: number) => ((at - from) / (to - from)) * width;
  let most = 0;
  let peak: { x: number; value: number } | null = null;
  const columns: { x: number; wide: number; lower: number; upper: number }[] = [];
  for (const bin of bins) {
    const [lower, upper] = partsOf(bin);
    if (lower + upper === 0) {
      continue;
    }
    const left = Math.max(0, place(bin.from) + GAP / 2);
    const right = Math.min(width, place(bin.to) - GAP / 2);
    const wide = Math.max(2, right - left);
    columns.push({ x: left, wide, lower, upper });
    if (lower + upper > most) {
      most = lower + upper;
      peak = { x: left + wide / 2, value: most };
    }
  }
  const paths: [string, string] = ["", ""];
  for (const { x, wide, lower, upper } of columns) {
    // Even a single one next to hundreds stays visible.
    const low = lower ? Math.max(3, (lower / most) * height) : 0;
    const high = upper ? Math.max(3, (upper / most) * height) : 0;
    paths[0] += low ? column(x, wide, 0, low, high === 0) : "";
    paths[1] += high ? column(x, wide, low ? low + 1 : 0, high, true) : "";
  }
  return { paths, peak };
}

/** Stands on the line y = 0 and grows upwards. */
function column(x: number, wide: number, from: number, height: number, top: boolean): string {
  const r = top ? Math.min(ROUND, wide / 2, height) : 0;
  return `M${x.toFixed(1)} ${(-from).toFixed(1)}v${(r - height).toFixed(1)}${r ? `q0 ${-r} ${r} ${-r}` : ""}h${(wide - 2 * r).toFixed(1)}${r ? `q${r} 0 ${r} ${r}` : ""}v${(height - r).toFixed(1)}z`;
}

/** Where the player was: a bar for each visit, cut where they changed servers, with the names where they fit. */
export function presenceOf(visits: Presence[], [from, to]: Stretch, width: number, height: number) {
  const place = (at: number) => Math.min(width, Math.max(0, ((at - from) / (to - from)) * width));
  const seen = visits.filter((visit) => visit.to >= from && visit.from <= to);
  const stays = seen.flatMap((visit) => visit.stays.map((stay) => ({
    server: stay.server, first: stay.from === visit.stays[0]!.from, x: place(stay.from), room: place(stay.to) - place(stay.from),
  })));
  return {
    bars: seen.map((visit) => `M${place(visit.from).toFixed(1)} 0h${Math.max(2, place(visit.to) - place(visit.from)).toFixed(1)}v${height}H${place(visit.from).toFixed(1)}z`).join(""),
    cuts: stays.filter(({ first, room, x }) => !first && room > 3 && x > 0).map(({ x }) => `M${(x - 1).toFixed(1)} 0h2v${height}h-2z`).join(""),
    names: stays.filter(({ server, room }) => room > server.length * 7 + 14),
  };
}

/** The servers the player was on in that time; empty when they were offline. */
export function serversIn(visits: Presence[], [from, to]: Stretch): string[] {
  const inside = visits.filter((visit) => visit.to >= from && visit.from <= to);
  return [...new Set(inside.flatMap(({ stays }) => stays.filter((stay) => stay.to >= from && stay.from < to).map(({ server }) => server)))];
}
