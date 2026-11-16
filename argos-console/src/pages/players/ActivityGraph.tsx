import {
  ArrowRightLeft, ChevronLeft, ChevronRight, Clapperboard, Crosshair, Flag, Gavel, Inbox, LogIn, LogOut, Maximize2,
  MessageSquare, MessageSquareWarning, Minus, Plus, ShieldAlert, ShieldBan, Skull, StickyNote, Terminal, X,
  type LucideIcon,
} from "lucide-react";
import {
  useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode, type RefObject,
} from "react";
import { Link } from "react-router";
import { useTimeline, type TimeWindow } from "../../api/queries";
import type { TimelineEntry, TimelineKind } from "../../api/types";
import { formatDateTime, formatDuration } from "../../lib/format";
import { ErrorNote, Facts, Loading, TextButton } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Recording, useRecordings, type BlackboxSummary } from "../cases/BlackboxSection";

/*
 * What a player did, as a chain of nodes in a window: each event a round node with its icon, from left to right in
 * time and linked by arrows in the order it happened. Nodes too close for one line move up or down; where even that
 * is not enough they gather into one node that zooms in when clicked. Dashed arcs link what belongs together: a report
 * to the case it opened, the case to its verdict and punishment, a flag to its blackbox recording. Long stretches
 * without anything are cut short to a narrow "…". The bar under the nodes shows the server the player was on, the
 * scrollbar under that the whole stretch: drag its window to move, its edges to zoom. A click on a node shows
 * everything about it in the side panel.
 */

export type GroupId = "sessions" | "chat" | "commands" | "game" | "flags" | "reports" | "recordings" | "punishments"
  | "cases";

export interface ActivityGroup {
  id: GroupId;
  label: string;
  kinds: TimelineKind[];
  color: string;
}

/** The kinds of the timeline in groups, to switch on and off. */
export const GROUPS: ActivityGroup[] = [
  { id: "sessions", label: "Sessions", kinds: ["session", "switch"], color: "var(--viz-sessions)" },
  { id: "chat", label: "Chat", kinds: ["chat", "filtered"], color: "var(--viz-chat)" },
  { id: "commands", label: "Commands", kinds: ["command"], color: "var(--viz-commands)" },
  { id: "game", label: "In game", kinds: ["game", "kill"], color: "var(--viz-game)" },
  { id: "flags", label: "Flags", kinds: ["flag"], color: "var(--viz-flags)" },
  { id: "reports", label: "Reports", kinds: ["report", "reported"], color: "var(--viz-reports)" },
  // Not a kind of the timeline but something to act on, so it wears the colour of actions.
  { id: "recordings", label: "Recordings", kinds: [], color: "var(--teal)" },
  { id: "punishments", label: "Punishments", kinds: ["punishment"], color: "var(--viz-punishments)" },
  { id: "cases", label: "Cases and notes", kinds: ["case", "note"], color: "var(--viz-cases)" },
];

const GROUP_OF = Object.fromEntries(GROUPS.flatMap((group) => group.kinds.map((kind) => [kind, group]))) as
  Record<TimelineKind, ActivityGroup>;
const RECORDINGS = GROUPS.find((group) => group.id === "recordings")!;

const ICONS: Record<TimelineKind, LucideIcon> = {
  session: LogIn,
  switch: ArrowRightLeft,
  punishment: Gavel,
  report: Flag,
  reported: MessageSquareWarning,
  flag: ShieldAlert,
  note: StickyNote,
  case: Inbox,
  chat: MessageSquare,
  command: Terminal,
  game: Skull,
  kill: Crosshair,
  filtered: ShieldBan,
};

/** The icon of a timeline entry, here and in the list. */
export function iconOf(entry: TimelineEntry): LucideIcon {
  return entry.kind === "game" && entry.data.type === "teleport" ? ArrowRightLeft : ICONS[entry.kind];
}

/** Entries that happened on a game server, so the moment around them can be opened. */
export const MOMENT_KINDS = new Set<TimelineKind>(["chat", "command", "flag", "game", "kill", "report", "reported",
  "switch", "filtered"]);

/** The moments of a case worth jumping to. */
const LANDMARK_KINDS = new Set<TimelineKind>(["report", "punishment", "case"]);

/** A stretch of time in milliseconds, with what to call it. */
export interface Range {
  from: number;
  to: number;
  label: string;
}

/** A moment to mark across the window, e.g. when the case was opened. */
export interface GraphMarker {
  at: string;
  label: string;
}

const SECOND = 1000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
/** The most entries loaded at once; older ones come on request. */
const LIMIT = 2000;
/** Quiet stretches up to this long stay to scale; longer ones may be cut short. */
const JOIN = 10 * MINUTE;
const PAD = 90 * SECOND;
/** The widest a long quiet stretch is drawn, in pixels. */
const CAP = 64;
const MARGIN = 28;
const K_MAX = 0.08;
/** Nodes: their size, how far apart they must be on one line, and the lines they may move to. */
const NODE = 30;
const RADIUS = NODE / 2;
const SPACING = NODE + 8;
const ROW = 58;
const ROWS = [0, -1, 1, -2, 2];
const MARKER_ROW = 16;
const AXIS = 34;
const SERVER_BAR = 22;
const SCROLLBAR = 26;
const TICK_STEPS = [SECOND, 5 * SECOND, 10 * SECOND, 30 * SECOND, MINUTE, 2 * MINUTE, 5 * MINUTE, 10 * MINUTE,
  15 * MINUTE, 30 * MINUTE, HOUR, 2 * HOUR, 3 * HOUR, 6 * HOUR, 12 * HOUR, DAY, 2 * DAY, 7 * DAY];

const dayLabel = new Intl.DateTimeFormat("en-GB", { weekday: "short", day: "numeric", month: "short" });
const shortDay = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short" });
const minuteLabel = new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit" });
const secondLabel = new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
const shortStamp = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
const fullStamp = new Intl.DateTimeFormat("en-GB", { weekday: "short", day: "numeric", month: "short", year: "numeric",
  hour: "2-digit", minute: "2-digit", second: "2-digit" });

// --- Time, cut short where nothing happened -------------------------------------------------------------------

interface Piece {
  start: number;
  end: number;
  gap: boolean;
}

interface Layout {
  pieces: Piece[];
  k: number;
  lefts: number[];
  total: number;
}

function piecesOf(times: number[]): Piece[] {
  const runs: [number, number][] = [];
  for (const at of [...times].sort((a, b) => a - b)) {
    const last = runs.at(-1);
    if (last && at - last[1] <= JOIN) {
      last[1] = Math.max(last[1], at);
    } else {
      runs.push([at, at]);
    }
  }
  const pieces: Piece[] = [];
  for (const [start, end] of runs) {
    if (pieces.length > 0) {
      pieces.push({ start: pieces.at(-1)!.end, end: start - PAD, gap: true });
    }
    pieces.push({ start: start - PAD, end: end + PAD, gap: false });
  }
  return pieces;
}

const clipped = (piece: Piece, k: number) => piece.gap && (piece.end - piece.start) * k > CAP;
const widthOf = (piece: Piece, k: number) => clipped(piece, k) ? CAP : (piece.end - piece.start) * k;

function layoutOf(pieces: Piece[], k: number): Layout {
  const lefts: number[] = [];
  let total = 0;
  for (const piece of pieces) {
    lefts.push(total);
    total += widthOf(piece, k);
  }
  return { pieces, k, lefts, total };
}

function xOf(layout: Layout, at: number): number {
  const { pieces, k } = layout;
  if (pieces.length === 0) {
    return 0;
  }
  if (at <= pieces[0]!.start) {
    return (at - pieces[0]!.start) * k;
  }
  const last = pieces.length - 1;
  if (at >= pieces[last]!.end) {
    return layout.total + (at - pieces[last]!.end) * k;
  }
  let low = 0;
  let high = last;
  while (low < high) {
    const middle = (low + high + 1) >> 1;
    if (pieces[middle]!.start <= at) {
      low = middle;
    } else {
      high = middle - 1;
    }
  }
  const piece = pieces[low]!;
  return layout.lefts[low]! + ((at - piece.start) / (piece.end - piece.start)) * widthOf(piece, k);
}

function timeOf(layout: Layout, x: number): number {
  const { pieces, k, lefts } = layout;
  if (pieces.length === 0) {
    return Date.now();
  }
  if (x <= 0) {
    return pieces[0]!.start + x / k;
  }
  if (x >= layout.total) {
    return pieces.at(-1)!.end + (x - layout.total) / k;
  }
  let low = 0;
  let high = pieces.length - 1;
  while (low < high) {
    const middle = (low + high + 1) >> 1;
    if (lefts[middle]! <= x) {
      low = middle;
    } else {
      high = middle - 1;
    }
  }
  const piece = pieces[low]!;
  return piece.start + ((x - lefts[low]!) / widthOf(piece, k)) * (piece.end - piece.start);
}

function fitK(pieces: Piece[], width: number): number {
  if (pieces.length === 0 || layoutOf(pieces, K_MAX).total <= width) {
    return K_MAX;
  }
  let low = 1e-12;
  let high = K_MAX;
  for (let step = 0; step < 60; step++) {
    const middle = Math.sqrt(low * high);
    if (layoutOf(pieces, middle).total > width) {
      high = middle;
    } else {
      low = middle;
    }
  }
  return low;
}

function floorLocal(at: number, step: number): number {
  if (step >= DAY) {
    const day = new Date(at);
    day.setHours(0, 0, 0, 0);
    return day.getTime();
  }
  const offset = new Date(at).getTimezoneOffset() * MINUTE;
  return at - ((((at - offset) % step) + step) % step);
}

function addLocal(at: number, step: number): number {
  if (step < DAY) {
    return at + step;
  }
  const next = new Date(at);
  next.setDate(next.getDate() + Math.round(step / DAY));
  return next.getTime();
}

const sameDay = (a: number, b: number) => new Date(a).toDateString() === new Date(b).toDateString();

// --- The nodes ---------------------------------------------------------------------------------------------------

interface GraphNode {
  key: number;
  group: ActivityGroup;
  icon: LucideIcon;
  at: number;
  title: string;
  /** Short, under the node. */
  label: string;
  detail: string | null;
  /** Everything searchable, in lower case. */
  text: string;
  entry: TimelineEntry;
  recording?: BlackboxSummary;
  /** The end of a session, drawn as its own node. */
  ending?: boolean;
}

const textOf = (entry: TimelineEntry) => [entry.title, entry.detail,
  typeof entry.data.server === "string" ? entry.data.server : "",
  (entry.data.player as { name?: string } | undefined)?.name ?? ""].filter(Boolean).join(" ").toLowerCase();

/** What fits under a node: the message of chat and commands, the cheat of a flag, the title otherwise. */
function labelOf(entry: TimelineEntry): string {
  if (entry.kind === "chat" || entry.kind === "command") {
    return entry.detail ?? entry.title;
  }
  if (entry.kind === "flag") {
    return entry.title.split(" ").slice(1).join(" ") || entry.title;
  }
  return entry.title;
}

function nodesOf(entries: TimelineEntry[], recordings: BlackboxSummary[], range: Range): GraphNode[] {
  const nodes: Omit<GraphNode, "key">[] = [];
  for (const entry of entries) {
    const group = GROUP_OF[entry.kind];
    if (!group) {
      continue;
    }
    const at = Date.parse(entry.at);
    if (entry.kind === "session") {
      nodes.push({ group, icon: LogIn, at, title: "Joined the network", label: "Joined", detail: entry.detail, text:
        `joined session ${textOf(entry)}`, entry });
      const ended = typeof entry.data.endedAt === "string" ? Date.parse(entry.data.endedAt) : null;
      if (ended !== null && ended <= range.to) {
        nodes.push({ group, icon: LogOut, at: ended, title: "Left the network", label: "Left",
          detail: entry.detail ? `after ${entry.detail}` : null, text: `left session ${textOf(entry)}`, entry, ending: true });
      }
      continue;
    }
    nodes.push({ group, icon: iconOf(entry), at, title: entry.title, label: labelOf(entry), detail: entry.detail,
      text: textOf(entry), entry });
  }
  for (const recording of recordings) {
    const cause = recording.trigger === "flag" ? "flagged" : "reported";
    const entry: TimelineEntry = {
      kind: recording.trigger === "flag" ? "flag" : "report",
      at: recording.at,
      title: `Recording: ${cause}${recording.detail ? ` for ${recording.detail}` : ""}`,
      detail: recording.hits > 0 ? `${recording.hits} ${recording.hits === 1 ? "hit" : "hits"} in the minute before`
        : "The minute before",
      data: { server: recording.server },
    };
    nodes.push({ group: RECORDINGS, icon: Clapperboard, at: Date.parse(recording.at), title: entry.title,
      label: "Recording", detail: entry.detail, text: `recording blackbox ${textOf(entry)}`, entry, recording });
  }
  return nodes.sort((a, b) => a.at - b.at).map((node, key) => ({ ...node, key }));
}

/** What belongs together: a report and its case, the case and its verdict and punishments, a flag and its recording. */
function relationsOf(nodes: GraphNode[]): [number, number][] {
  const pairs: [number, number][] = [];
  const cases = new Map<number, { reports: GraphNode[]; opened?: GraphNode; verdict?: GraphNode; punishments: GraphNode[] }>();
  for (const node of nodes) {
    const caseId = typeof node.entry.data.caseId === "number" ? node.entry.data.caseId : null;
    if (caseId === null || node.recording) {
      continue;
    }
    const entry = cases.get(caseId) ?? { reports: [], punishments: [] };
    cases.set(caseId, entry);
    if (node.entry.kind === "report") {
      entry.reports.push(node);
    } else if (node.entry.kind === "case" && node.entry.title.endsWith("opened")) {
      entry.opened ??= node;
    } else if (node.entry.kind === "case" && node.entry.title.includes("decided")) {
      entry.verdict = node;
    } else if (node.entry.kind === "punishment") {
      entry.punishments.push(node);
    }
  }
  for (const { reports, opened, verdict, punishments } of cases.values()) {
    if (opened) {
      reports.forEach((report) => pairs.push([report.key, opened.key]));
      if (verdict) {
        pairs.push([opened.key, verdict.key]);
      }
    }
    const decider = verdict ?? opened;
    if (decider) {
      punishments.forEach((punishment) => pairs.push([decider.key, punishment.key]));
    }
  }
  for (const node of nodes) {
    if (!node.recording) {
      continue;
    }
    const kind = node.recording.trigger === "flag" ? "flag" : "report";
    const cause = nodes.filter((other) => !other.recording && other.entry.kind === kind
      && other.entry.data.server === node.recording!.server && other.at <= node.at + 2 * SECOND
      && other.at >= node.at - MINUTE)
      .sort((a, b) => Math.abs(node.at - a.at) - Math.abs(node.at - b.at))[0];
    if (cause) {
      pairs.push([cause.key, node.key]);
    }
  }
  return pairs;
}

interface ServerSpan {
  from: number;
  to: number;
  server: string;
}

/** Which server the client was on, from the sessions and the moves between servers. */
function serverSpans(nodes: GraphNode[], now: number): ServerSpan[] {
  const spans: ServerSpan[] = [];
  let open: ServerSpan | null = null;
  const close = (at: number) => {
    if (open) {
      open.to = Math.max(open.from, at);
      spans.push(open);
      open = null;
    }
  };
  for (const node of nodes) {
    if (node.recording) {
      continue;
    }
    if (node.entry.kind === "switch" && typeof node.entry.data.server === "string") {
      close(node.at);
      open = { from: node.at, to: node.at, server: node.entry.data.server };
    } else if (node.entry.kind === "session") {
      close(node.at);
    }
  }
  close(now);
  return spans;
}

function useWidth(ref: RefObject<HTMLElement | null>): number {
  const [width, setWidth] = useState(0);
  useLayoutEffect(() => {
    const element = ref.current;
    if (!element) {
      return;
    }
    setWidth(element.clientWidth);
    const observer = new ResizeObserver(([entry]) => setWidth(Math.floor(entry!.contentRect.width)));
    observer.observe(element);
    return () => observer.disconnect();
  }, [ref]);
  return width;
}

const FIELD = "min-w-0 max-w-full rounded-md border border-line-strong bg-surface px-2 py-1 text-[0.8125rem] text-ink";

interface Placed {
  node: GraphNode;
  /** More than one where nodes were too close to show apart. */
  members: GraphNode[];
  x: number;
  y: number;
  /** Room to the nodes before and after on the same line, for the label. */
  before: number;
  after: number;
}

/**
 * @param around the stretch loaded first, e.g. the two weeks before a case up to its verdict
 * @param hidden the groups switched off, here and in the list under it
 * @param onShowInList shows the list under the window around a moment
 */
export function ActivityGraph({ playerId, around, markers = [], hidden, onToggle, onMoment, onShowInList }: {
  playerId: string;
  around: Range;
  markers?: GraphMarker[];
  hidden: GroupId[];
  onToggle: (id: GroupId) => void;
  onMoment: (entry: TimelineEntry) => void;
  onShowInList: (at: number) => void;
}) {
  const presets = useMemo(() => {
    const now = Date.now();
    const last = (days: number, label: string): Range => ({ from: now - days * DAY, to: now, label });
    return [around, last(1, "Last 24 hours"), last(7, "Last 7 days"), last(30, "Last 30 days"), last(90, "Last 90 days"),
      last(365, "Last year")].filter((preset, index, all) => all.findIndex((other) => other.label === preset.label) === index);
  }, [around]);
  const [presetIndex, setPresetIndex] = useState(0);
  const range = presets[presetIndex] ?? around;
  const stretch = useMemo<TimeWindow>(() => ({
    from: new Date(range.from).toISOString(), to: new Date(range.to).toISOString(),
  }), [range]);
  const timeline = useTimeline(playerId, [], stretch, LIMIT);
  const recordings = useRecordings(playerId, stretch.from, stretch.to);
  const [now] = useState(() => Date.now());
  const nodes = useMemo(() => nodesOf(timeline.data?.pages.flatMap((page) => page.entries) ?? [],
    recordings.data ?? [], range), [timeline.data, recordings.data, range]);
  const relations = useMemo(() => relationsOf(nodes), [nodes]);
  const spans = useMemo(() => serverSpans(nodes, Math.min(now, range.to)), [nodes, now, range.to]);
  const shown = useMemo(() => nodes.filter((node) => !hidden.includes(node.group.id)), [nodes, hidden]);
  const marks = useMemo(() => markers.map((marker) => ({ ...marker, t: Date.parse(marker.at) }))
    .filter((marker) => marker.t >= range.from && marker.t <= range.to), [markers, range]);
  const pieces = useMemo(() => piecesOf([...shown.map((node) => node.at), ...marks.map((marker) => marker.t)]),
    [shown, marks]);
  const counts = useMemo(() => {
    const result = new Map<GroupId, number>();
    for (const node of nodes) {
      if (!node.ending) {
        result.set(node.group.id, (result.get(node.group.id) ?? 0) + 1);
      }
    }
    return result;
  }, [nodes]);

  const box = useRef<HTMLDivElement>(null);
  const width = useWidth(box);
  const fit = useMemo(() => fitK(pieces, Math.max(1, width - 2 * MARGIN)), [pieces, width]);
  const [view, setView] = useState<{ k: number; center: number } | null>(null);
  const k = view ? Math.min(K_MAX, Math.max(view.k, fit)) : fit;
  const layout = useMemo(() => layoutOf(pieces, k), [pieces, k]);
  const fitLayout = useMemo(() => layoutOf(pieces, fit), [pieces, fit]);
  const first = pieces[0]?.start ?? range.from;
  const last = pieces.at(-1)?.end ?? range.to;
  const clampTime = (at: number) => Math.min(last, Math.max(first, at));
  const center = view ? clampTime(view.center) : timeOf(layout, layout.total / 2);
  const offset = width / 2 - xOf(layout, center);
  const X = (at: number) => offset + xOf(layout, at);
  const T = (x: number) => timeOf(layout, x - offset);
  const fitOffset = width / 2 - fitLayout.total / 2;
  const fitX = (at: number) => fitOffset + xOf(fitLayout, at);
  const fitT = (x: number) => timeOf(fitLayout, x - fitOffset);

  const [selected, setSelected] = useState<number | null>(null);
  const [hover, setHover] = useState<Placed | null>(null);
  const [query, setQuery] = useState("");
  const [matchIndex, setMatchIndex] = useState(-1);
  const needle = query.trim().toLowerCase();
  const matches = useMemo(() => needle ? shown.filter((node) => node.text.includes(needle)) : [], [shown, needle]);
  const matched = useMemo(() => new Set(matches.map((node) => node.key)), [matches]);
  const selectedNode = selected === null ? undefined : nodes[selected];
  const announce = useId();
  const arrow = useId();

  const top = (marks.length > 0 ? MARKER_ROW : 0) + AXIS;
  const rowY = (row: number) => top + 10 + (row + 2) * ROW + RADIUS;
  const serverY = rowY(2) + RADIUS + 26;
  const height = serverY + SERVER_BAR + 6;

  // Placing the nodes: on the middle line where there is room, else one line up or down, else into the node before.
  const placed: Placed[] = [];
  const indexOf = new Map<number, number>();
  if (width > 0) {
    const lastOnRow = new Map<number, number>();
    const previousOnRow = new Map<number, Placed>();
    for (const node of shown) {
      const x = X(node.at);
      const row = ROWS.find((candidate) => (lastOnRow.get(candidate) ?? -Infinity) + SPACING <= x);
      if (row === undefined && placed.length > 0) {
        placed.at(-1)!.members.push(node);
        indexOf.set(node.key, placed.length - 1);
        continue;
      }
      const line = row ?? 0;
      const previous = previousOnRow.get(line);
      if (previous) {
        previous.after = x - previous.x;
      }
      const item: Placed = { node, members: [node], x, y: rowY(line), before: previous ? x - previous.x : Infinity,
        after: Infinity };
      lastOnRow.set(line, x);
      previousOnRow.set(line, item);
      indexOf.set(node.key, placed.length);
      placed.push(item);
    }
  }
  const inView = (x: number, margin = 60) => x >= -margin && x <= width + margin;

  function zoomAt(factor: number, x = width / 2) {
    const at = T(x);
    const next = Math.min(K_MAX, Math.max(fit, k * factor));
    if (next <= fit * 1.0001) {
      setView(null);
      return;
    }
    const nextLayout = layoutOf(pieces, next);
    const nextOffset = x - xOf(nextLayout, at);
    setView({ k: next, center: clampTime(timeOf(nextLayout, width / 2 - nextOffset)) });
  }

  function pan(pixels: number) {
    setView({ k, center: clampTime(timeOf(layout, xOf(layout, center) + pixels)) });
  }

  /** Brings a moment to the middle, zoomed in far enough for the nodes around it to stand apart. */
  function goTo(at: number) {
    setView({ k: Math.min(K_MAX, Math.max(k, width / (20 * MINUTE))), center: clampTime(at) });
  }

  function pick(node: GraphNode | undefined) {
    setSelected(node?.key ?? null);
    if (node && !inView(X(node.at), -40)) {
      goTo(node.at);
    }
  }

  function step(direction: 1 | -1) {
    const index = selectedNode ? shown.findIndex((node) => node.key === selectedNode.key) : -1;
    const fromCenter = shown.findIndex((node) => node.at >= center);
    const next = index >= 0 ? index + direction : direction === 1 ? Math.max(0, fromCenter)
      : (fromCenter < 0 ? shown.length - 1 : fromCenter - 1);
    pick(shown[Math.min(shown.length - 1, Math.max(0, next))]);
  }

  function goToMatch(direction: 1 | -1) {
    if (matches.length === 0) {
      return;
    }
    const next = (matchIndex + direction + matches.length) % matches.length;
    setMatchIndex(next);
    setSelected(matches[next]!.key);
    goTo(matches[next]!.at);
  }

  /** A node standing for several: zoom in on them until they stand apart. */
  function open(item: Placed) {
    if (item.members.length === 1) {
      setSelected(item.node.key);
      return;
    }
    const from = item.members[0]!.at;
    const to = item.members.at(-1)!.at;
    const spread = Math.max(SECOND, to - from);
    const wanted = (item.members.length * SPACING) / (ROWS.length * spread);
    setView({ k: Math.min(K_MAX, Math.max(k * 2, wanted)), center: clampTime((from + to) / 2) });
  }

  const drag = useRef<{ x: number; centerX: number; moved: boolean } | null>(null);
  const canvas = useRef<HTMLDivElement>(null);
  const wheel = useRef<(event: WheelEvent) => void>(() => undefined);
  useEffect(() => {
    wheel.current = (event: WheelEvent) => {
      const x = event.clientX - (canvas.current?.getBoundingClientRect().left ?? 0);
      if (event.ctrlKey || event.metaKey) {
        event.preventDefault();
        zoomAt(Math.exp(-event.deltaY * 0.0025), x);
      } else if (event.shiftKey || Math.abs(event.deltaX) > Math.abs(event.deltaY)) {
        event.preventDefault();
        pan(event.shiftKey ? event.deltaY : event.deltaX);
      }
    };
  });
  useEffect(() => {
    const element = canvas.current;
    if (!element) {
      return;
    }
    const listener = (event: WheelEvent) => wheel.current(event);
    element.addEventListener("wheel", listener, { passive: false });
    return () => element.removeEventListener("wheel", listener);
  }, []);

  function onKey(event: KeyboardEvent<HTMLDivElement>) {
    const keys: Record<string, () => void> = {
      ArrowRight: () => event.shiftKey ? pan(width * 0.3) : step(1),
      ArrowLeft: () => event.shiftKey ? pan(-width * 0.3) : step(-1),
      "+": () => zoomAt(1.6),
      "=": () => zoomAt(1.6),
      "-": () => zoomAt(1 / 1.6),
      "0": () => setView(null),
      Escape: () => setSelected(null),
    };
    const action = keys[event.key];
    if (action) {
      event.preventDefault();
      action();
    }
  }

  // The time axis: ticks at least 96 px apart, with the date where a day begins.
  const tickStep = TICK_STEPS.find((candidate) => candidate * k >= 96) ?? TICK_STEPS.at(-1)!;
  const ticks: { x: number; at: number; time: string; date: string | null }[] = [];
  if (width > 0) {
    const leftTime = T(0);
    const rightTime = T(width);
    layout.pieces.forEach((piece, index) => {
      const left = offset + layout.lefts[index]!;
      if (clipped(piece, k) || left > width || left + widthOf(piece, k) < 0) {
        return;
      }
      let at = floorLocal(Math.max(piece.start, leftTime), tickStep);
      if (at < Math.max(piece.start, leftTime)) {
        at = addLocal(at, tickStep);
      }
      let firstInPiece = true;
      for (; at <= Math.min(piece.end, rightTime) && ticks.length < 200; at = addLocal(at, tickStep)) {
        const previous = ticks.at(-1);
        ticks.push({
          x: X(at),
          at,
          time: tickStep >= DAY ? shortDay.format(at) : tickStep < MINUTE ? secondLabel.format(at) : minuteLabel.format(at),
          date: tickStep < DAY && (!previous || !sameDay(previous.at, at)) ? dayLabel.format(at) : null,
        });
        firstInPiece = false;
      }
      if (firstInPiece) {
        const at = Math.max(piece.start + PAD, leftTime);
        const previous = ticks.at(-1);
        ticks.push({ x: Math.max(0, left), at, time: minuteLabel.format(at),
          date: !previous || !sameDay(previous.at, at) ? dayLabel.format(at) : null });
      }
    });
  }
  const bands = layout.pieces.flatMap((piece, index) => clipped(piece, k)
    ? [[offset + layout.lefts[index]!, offset + layout.lefts[index]! + CAP] as const] : []);
  const clear = (x: number, text: string) => {
    const right = x + 3 + text.length * 6.5;
    return !bands.some(([left, end]) => x + 3 < end && right > left);
  };
  let lastMarkLabel = -Infinity;
  const markLines = marks.map((marker) => {
    const x = X(marker.t);
    const show = x - lastMarkLabel >= 80;
    if (show) {
      lastMarkLabel = x;
    }
    return { ...marker, x, show };
  });

  const visibleFrom = width > 0 ? T(0) : first;
  const visibleTo = width > 0 ? T(width) : last;
  const landmarks = shown.filter((node) => node.recording || (!node.ending && LANDMARK_KINDS.has(node.entry.kind)))
    .slice(-30);
  const related = selectedNode ? relations.flatMap(([a, b]) => a === selectedNode.key ? [b] : b === selectedNode.key ? [a] : [])
    .map((key) => nodes[key]!).filter((node) => !hidden.includes(node.group.id)) : [];
  const serverAt = (at: number) => spans.find((span) => span.from <= at && at <= span.to)?.server ?? null;

  // The scrollbar: the whole stretch, the window of what is shown, and its edges to zoom with.
  const thumbLeft = view ? Math.max(0, fitX(visibleFrom)) : 0;
  const thumbRight = view ? Math.min(width, fitX(visibleTo)) : width;
  const scroll = useRef<{ mode: "move" | "left" | "right"; x: number; left: number; right: number } | null>(null);
  function scrollTo(left: number, right: number) {
    const from = fitT(Math.max(0, left));
    const to = fitT(Math.min(width, right));
    const nextK = Math.min(K_MAX, Math.max(fit, (width / Math.max(8, right - left)) * fit));
    if (nextK <= fit * 1.0001) {
      setView(null);
    } else {
      setView({ k: nextK, center: clampTime((from + to) / 2) });
    }
  }

  return (
    <div className="flex flex-col gap-3 rounded-lg border border-line bg-surface p-4">
      <div className="flex flex-wrap items-center gap-2">
        <label className="flex min-w-0 flex-1 basis-[14rem] items-center gap-2">
          <span className="sr-only">Highlight</span>
          <input type="search" value={query} placeholder="Highlight a word, a player, a server…"
            onChange={(event) => { setQuery(event.target.value); setMatchIndex(-1); }}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                event.preventDefault();
                goToMatch(event.shiftKey ? -1 : 1);
              }
            }}
            className={`${FIELD} flex-1`} />
        </label>
        {needle ? (
          <span className="flex items-center gap-1 text-[0.8125rem] text-ink-2">
            <span aria-live="polite">
              {matches.length === 0 ? "No match" : matchIndex < 0 ? `${matches.length} found`
                : `${matchIndex + 1} of ${matches.length}`}
            </span>
            <Button size="sm" variant="quiet" aria-label="Previous match" disabled={matches.length === 0}
              onClick={() => goToMatch(-1)} icon={<ChevronLeft aria-hidden className="size-4" />} />
            <Button size="sm" variant="quiet" aria-label="Next match" disabled={matches.length === 0}
              onClick={() => goToMatch(1)} icon={<ChevronRight aria-hidden className="size-4" />} />
          </span>
        ) : null}
        <select aria-label="Jump to" value="" className={`${FIELD} w-full sm:w-auto sm:max-w-[20rem]`}
          disabled={shown.length === 0 && marks.length === 0}
          onChange={(event) => {
            const [kind, value] = event.target.value.split(":");
            if (kind === "node") {
              const node = nodes[Number(value)];
              setSelected(node?.key ?? null);
              if (node) {
                goTo(node.at);
              }
            } else if (kind === "time") {
              goTo(Number(value));
            }
          }}>
          <option value="">Jump to…</option>
          {shown.length > 0 ? <option value={`node:${shown[0]!.key}`}>The first thing</option> : null}
          {markLines.map((marker) => (
            <option key={`${marker.label}-${marker.at}`} value={`time:${marker.t}`}>
              {marker.label}, {shortStamp.format(marker.t)}
            </option>
          ))}
          {landmarks.map((node) => (
            <option key={node.key} value={`node:${node.key}`}>{node.title}, {shortStamp.format(node.at)}</option>
          ))}
          {shown.length > 0 ? <option value={`node:${shown.at(-1)!.key}`}>The latest thing</option> : null}
        </select>
        <label className="flex items-center">
          <span className="sr-only">Go to a time</span>
          <input type="datetime-local" step={1} className={FIELD}
            onChange={(event) => {
              const at = new Date(event.target.value).getTime();
              if (!Number.isNaN(at)) {
                goTo(at);
              }
            }} />
        </label>
        <span className="flex items-center gap-0.5">
          <Button size="sm" variant="quiet" aria-label="Move back" onClick={() => pan(-width * 0.6)}
            icon={<ChevronLeft aria-hidden className="size-4" />} />
          <Button size="sm" variant="quiet" aria-label="Zoom out" disabled={view === null} onClick={() => zoomAt(1 / 1.6)}
            icon={<Minus aria-hidden className="size-4" />} />
          <Button size="sm" variant="quiet" aria-label="Zoom in" disabled={k >= K_MAX} onClick={() => zoomAt(1.6)}
            icon={<Plus aria-hidden className="size-4" />} />
          <Button size="sm" variant="quiet" aria-label="Move on" onClick={() => pan(width * 0.6)}
            icon={<ChevronRight aria-hidden className="size-4" />} />
          <Button size="sm" variant="quiet" disabled={view === null} onClick={() => setView(null)}
            icon={<Maximize2 aria-hidden className="size-4" />}>Fit</Button>
        </span>
        <select aria-label="Time range" value={presetIndex} className={FIELD}
          onChange={(event) => { setPresetIndex(Number(event.target.value)); setView(null); setSelected(null); }}>
          {presets.map((preset, index) => <option key={preset.label} value={index}>{preset.label}</option>)}
        </select>
      </div>

      <p className="text-[0.8125rem] text-ink-2">
        <span className="font-semibold text-ink">{shown.length.toLocaleString("en-GB")}</span>
        {shown.length === 1 ? " event" : " events"}
        {shown.length > 0 ? `, ${shortStamp.format(shown[0]!.at)} – ${shortStamp.format(shown.at(-1)!.at)}` : ""}
        {view && shown.length > 0
          ? <span className="text-ink-3"> · showing {shortStamp.format(visibleFrom)} – {shortStamp.format(visibleTo)}</span>
          : null}
      </p>

      <div className="flex flex-col overflow-hidden rounded-md border border-line lg:flex-row">
        <div className="min-w-0 flex-1 bg-bg/60">
          <div ref={box} className="relative">
            <div ref={canvas} tabIndex={0} role="group" onKeyDown={onKey} aria-describedby={announce}
              aria-label="What the player did, as nodes in time. The arrow keys go from one event to the next, with Shift they move along; plus and minus zoom, 0 shows everything."
              className={`relative overflow-hidden focus-visible:outline-2 focus-visible:-outline-offset-2
                focus-visible:outline-[var(--focus)] ${timeline.isFetching ? "opacity-70" : ""}`}
              style={{ height }}>
              {width === 0 || timeline.isPending ? (
                <div className="flex h-full items-center justify-center"><Loading label="Loading what the player did…" /></div>
              ) : timeline.isError ? (
                <div className="p-4"><ErrorNote error={timeline.error} /></div>
              ) : (
                <>
                  <svg aria-hidden width={width} height={height}
                    className="absolute inset-0 block cursor-grab touch-pan-y select-none active:cursor-grabbing"
                    onPointerDown={(event) => {
                      event.currentTarget.setPointerCapture(event.pointerId);
                      drag.current = { x: event.clientX, centerX: xOf(layout, center), moved: false };
                    }}
                    onPointerMove={(event) => {
                      if (!drag.current) {
                        return;
                      }
                      const dx = event.clientX - drag.current.x;
                      if (Math.abs(dx) > 3) {
                        drag.current.moved = true;
                      }
                      if (drag.current.moved) {
                        setView({ k, center: clampTime(timeOf(layout, drag.current.centerX - dx)) });
                      }
                    }}
                    onPointerUp={() => {
                      if (drag.current && !drag.current.moved) {
                        setSelected(null);
                      }
                      drag.current = null;
                    }}
                    onPointerCancel={() => { drag.current = null; }}
                    onDoubleClick={(event) => zoomAt(2.5, event.clientX - event.currentTarget.getBoundingClientRect().left)}>
                    <defs>
                      <marker id={arrow} viewBox="0 0 8 8" refX={7} refY={4} markerWidth={7} markerHeight={7}
                        orient="auto-start-reverse">
                        <path d="M0,0.5L7.5,4L0,7.5Z" fill="var(--line-strong)" />
                      </marker>
                    </defs>
                    <line x1={0} x2={width} y1={rowY(0)} y2={rowY(0)} stroke="var(--line)" strokeDasharray="2 6" />
                    {bands.map(([left], index) => {
                      const piece = layout.pieces.filter((candidate) => clipped(candidate, k))[index]!;
                      return (
                        <g key={`gap-${piece.start}`}>
                          <rect x={left} y={top - 18} width={CAP} height={serverY - top + 14} fill="var(--surface-2)" />
                          <text x={left + CAP / 2} y={top - 7} textAnchor="middle" fontSize={10} fill="var(--ink-3)">
                            … {formatDuration(Math.round((piece.end - piece.start + 2 * PAD) / 1000))}
                          </text>
                        </g>
                      );
                    })}
                    {ticks.map((tick) => (
                      <g key={tick.x}>
                        <line x1={Math.round(tick.x) + 0.5} x2={Math.round(tick.x) + 0.5} y1={top - 4} y2={serverY - 6}
                          stroke="var(--line)" strokeOpacity={0.6} />
                        {tick.date ? (
                          <text x={tick.x + 3} y={top - AXIS + 12} fontSize={11} fontWeight={600} fill="var(--ink-2)">
                            {tick.date}
                          </text>
                        ) : null}
                        {clear(tick.x, tick.time) ? (
                          <text x={tick.x + 3} y={top - 7} fontSize={11} fill="var(--ink-3)" className="tabular-nums">
                            {tick.time}
                          </text>
                        ) : null}
                      </g>
                    ))}
                    {markLines.map((marker) => !inView(marker.x) ? null : (
                      <g key={`${marker.label}-${marker.at}`}>
                        <line x1={Math.round(marker.x) + 0.5} x2={Math.round(marker.x) + 0.5} y1={MARKER_ROW - 2}
                          y2={serverY - 6} stroke="var(--ink-2)" strokeOpacity={0.7} />
                        {marker.show ? (
                          <text x={marker.x > width - 90 ? marker.x - 4 : marker.x + 4} y={MARKER_ROW - 5} fontSize={11}
                            fontWeight={600} fill="var(--ink-2)" textAnchor={marker.x > width - 90 ? "end" : "start"}>
                            {marker.label}
                          </text>
                        ) : null}
                      </g>
                    ))}
                    {/* The order things happened in. */}
                    {placed.map((item, index) => {
                      const next = placed[index + 1];
                      if (!next || (!inView(item.x) && !inView(next.x) && Math.sign(item.x) === Math.sign(next.x - width))) {
                        return null;
                      }
                      const dx = next.x - item.x;
                      const dy = next.y - item.y;
                      const length = Math.hypot(dx, dy);
                      if (length < NODE + 4) {
                        return null;
                      }
                      const ux = dx / length;
                      const uy = dy / length;
                      return (
                        <line key={`chain-${item.node.key}`} x1={item.x + ux * (RADIUS + 2)} y1={item.y + uy * (RADIUS + 2)}
                          x2={next.x - ux * (RADIUS + 3)} y2={next.y - uy * (RADIUS + 3)} stroke="var(--line-strong)"
                          strokeWidth={1.5} markerEnd={`url(#${arrow})`}
                          opacity={needle && !matched.has(item.node.key) && !matched.has(next.node.key) ? 0.3 : 1} />
                      );
                    })}
                    {/* What belongs together. */}
                    {relations.map(([a, b]) => {
                      const from = indexOf.get(a);
                      const to = indexOf.get(b);
                      if (from === undefined || to === undefined || from === to) {
                        return null;
                      }
                      const start = placed[from]!;
                      const end = placed[to]!;
                      if (!inView(start.x, width) && !inView(end.x, width)) {
                        return null;
                      }
                      const lift = Math.min(90, 26 + Math.abs(end.x - start.x) / 6);
                      const highlight = selectedNode && (selectedNode.key === a || selectedNode.key === b);
                      return (
                        <path key={`rel-${a}-${b}`} fill="none" strokeWidth={highlight ? 2 : 1.5} strokeDasharray="5 4"
                          stroke={highlight ? "var(--focus)" : "var(--ink-3)"}
                          d={`M${start.x},${start.y - RADIUS}C${start.x},${Math.min(start.y, end.y) - lift} ${end.x},${Math.min(start.y, end.y) - lift} ${end.x},${end.y - RADIUS}`} />
                      );
                    })}
                    {/* Labels under the nodes, where there is room. */}
                    {placed.map((item) => {
                      if (!inView(item.x) || item.members.length > 1) {
                        return null;
                      }
                      // Centred under the node, so no wider than the room to either neighbour: labels never meet.
                      const room = Math.min(150, item.before, item.after) - 6;
                      const chars = Math.floor(room / 6);
                      if (chars < 5) {
                        return null;
                      }
                      const text = item.node.label.length > chars ? `${item.node.label.slice(0, chars - 1)}…` : item.node.label;
                      return (
                        <text key={`label-${item.node.key}`} x={item.x} y={item.y + RADIUS + 13} fontSize={11}
                          textAnchor="middle" fill="var(--ink-2)"
                          opacity={needle && !matched.has(item.node.key) ? 0.3 : 1}>{text}</text>
                      );
                    })}
                    {/* The server the client was on. */}
                    {spans.map((span) => {
                      const left = Math.max(-4, X(span.from));
                      const right = Math.min(width + 4, X(span.to));
                      if (right < 0 || left > width || right - left < 2) {
                        return null;
                      }
                      const textX = Math.max(left, 0) + 8;
                      const fits = right - textX > span.server.length * 6.5 + 4;
                      return (
                        <g key={`server-${span.from}`}>
                          <rect x={left + 1} y={serverY} width={Math.max(1, right - left - 2)} height={SERVER_BAR - 4} rx={4}
                            fill="var(--surface-3)" />
                          {fits ? (
                            <text x={textX} y={serverY + 13} fontSize={11} fill="var(--ink-2)" fontWeight={600}>
                              {span.server}
                            </text>
                          ) : null}
                        </g>
                      );
                    })}
                    {shown.length === 0 ? (
                      <text x={width / 2} y={rowY(0)} textAnchor="middle" fontSize={13} fill="var(--ink-3)">
                        Nothing recorded in this stretch.
                      </text>
                    ) : null}
                  </svg>
                  {placed.map((item) => inView(item.x, RADIUS) ? (
                    <NodeButton key={item.node.key} item={item} selected={item.members.some((member) => member.key === selected)}
                      faded={needle !== "" && !item.members.some((member) => matched.has(member.key))}
                      matched={item.members.some((member) => matched.has(member.key))}
                      onOpen={() => open(item)} onHover={(on) => setHover(on ? item : null)} />
                  ) : null)}
                  {hover ? <Peek item={hover} width={width} /> : null}
                </>
              )}
            </div>
          </div>
          {width > 0 && shown.length > 0 && !timeline.isPending ? (
            <svg aria-hidden width={width} height={SCROLLBAR} className="block touch-pan-y select-none border-t border-line"
              onPointerDown={(event) => {
                event.currentTarget.setPointerCapture(event.pointerId);
                const x = event.clientX - event.currentTarget.getBoundingClientRect().left;
                const near = (edge: number) => Math.abs(x - edge) <= 7;
                const mode = view && near(thumbLeft) ? "left" : view && near(thumbRight) ? "right"
                  : x >= thumbLeft && x <= thumbRight ? "move" : null;
                if (mode === null) {
                  // A click beside the window moves it there.
                  const half = (thumbRight - thumbLeft) / 2;
                  scrollTo(x - half, x + half);
                  scroll.current = { mode: "move", x, left: x - half, right: x + half };
                } else {
                  scroll.current = { mode, x, left: thumbLeft, right: thumbRight };
                }
              }}
              onPointerMove={(event) => {
                const state = scroll.current;
                if (!state) {
                  return;
                }
                const dx = event.clientX - event.currentTarget.getBoundingClientRect().left - state.x;
                if (state.mode === "move") {
                  scrollTo(state.left + dx, state.right + dx);
                } else if (state.mode === "left") {
                  scrollTo(Math.min(state.left + dx, state.right - 8), state.right);
                } else {
                  scrollTo(state.left, Math.max(state.right + dx, state.left + 8));
                }
              }}
              onPointerUp={() => { scroll.current = null; }}
              onPointerCancel={() => { scroll.current = null; }}>
              <rect x={0} y={0} width={width} height={SCROLLBAR} fill="var(--surface-2)" />
              {shown.map((node) => (
                <rect key={node.key} x={fitX(node.at) - 0.75} y={7} width={1.5} height={SCROLLBAR - 14}
                  fill={node.group.color} />
              ))}
              <rect x={thumbLeft + 1} y={3} width={Math.max(10, thumbRight - thumbLeft - 2)} height={SCROLLBAR - 6} rx={5}
                fill="var(--teal)" fillOpacity={0.14} stroke="var(--teal)" strokeWidth={1.5} className="cursor-grab" />
              {view ? (
                <>
                  <rect x={thumbLeft + 1} y={6} width={4} height={SCROLLBAR - 12} rx={2} fill="var(--teal)"
                    className="cursor-ew-resize" />
                  <rect x={Math.max(thumbLeft + 6, thumbRight - 5)} y={6} width={4} height={SCROLLBAR - 12} rx={2}
                    fill="var(--teal)" className="cursor-ew-resize" />
                </>
              ) : null}
            </svg>
          ) : null}
          <p id={announce} aria-live="polite" className="sr-only">
            {selectedNode ? `${fullStamp.format(selectedNode.at)}: ${selectedNode.title}`
              + (selectedNode.detail ? `, ${selectedNode.detail}` : "") : ""}
          </p>
        </div>
        <aside aria-label="About the event" className="flex shrink-0 flex-col border-t border-line bg-surface
          lg:w-80 lg:border-l lg:border-t-0">
          {selectedNode ? (
            <Detail node={selectedNode} server={serverAt(selectedNode.at)} related={related}
              onClose={() => setSelected(null)} onMoment={onMoment} onShowInList={() => onShowInList(selectedNode.at)}
              onStep={step} onPick={(node) => { setSelected(node.key); goTo(node.at); }} />
          ) : (
            <div className="flex flex-col gap-2 p-4 text-[0.8125rem] text-ink-3">
              <p className="font-medium text-ink-2">Click a node to see everything about it.</p>
              <p>Drag the window to move along; hold Ctrl and use the wheel, double-click, or pull the edges of the bar
                at the bottom to zoom. A node with a number holds several that were too close together: click it to zoom
                in on them.</p>
              <p>Arrows show the order things happened in; dashed arcs link what belongs together, like a report and its
                case. The grey bar under the nodes is the server the player was on.</p>
            </div>
          )}
        </aside>
      </div>

      {timeline.hasNextPage ? (
        <p className="text-[0.8125rem] text-ink-2">
          This shows the latest {nodes.length.toLocaleString("en-GB")} events of the stretch.{" "}
          <TextButton disabled={timeline.isFetchingNextPage} onClick={() => void timeline.fetchNextPage()}>
            {timeline.isFetchingNextPage ? "Loading…" : "Load older ones"}
          </TextButton>
        </p>
      ) : null}

      <div role="group" aria-label="Show in the window and in the list" className="flex flex-wrap gap-1.5">
        {GROUPS.map((group) => {
          const on = !hidden.includes(group.id);
          return (
            <button key={group.id} type="button" aria-pressed={on} onClick={() => onToggle(group.id)}
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[0.8125rem] transition-colors
                ${on ? "border-line-strong text-ink hover:bg-surface-2" : "border-line text-ink-3 hover:text-ink"}`}>
              <svg aria-hidden viewBox="0 0 10 10" className="size-2.5 shrink-0">
                <circle cx={5} cy={5} r={4.25} fill={on ? group.color : "none"} stroke={group.color} strokeWidth={1.5} />
              </svg>
              {group.label}
              <span className="text-ink-3">{(counts.get(group.id) ?? 0).toLocaleString("en-GB")}</span>
            </button>
          );
        })}
      </div>
    </div>
  );
}

/** One node: the icon of its kind in a ring of its colour; with a count where it stands for several. */
function NodeButton({ item, selected, faded, matched, onOpen, onHover }: {
  item: Placed;
  selected: boolean;
  faded: boolean;
  matched: boolean;
  onOpen: () => void;
  onHover: (on: boolean) => void;
}) {
  const { node, members } = item;
  const Icon = node.icon;
  const many = members.length > 1;
  return (
    <button type="button" aria-pressed={selected}
      aria-label={many ? `${members.length} events from ${secondLabel.format(members[0]!.at)}, zoom in`
        : `${secondLabel.format(node.at)}, ${node.group.label}: ${node.title}`}
      style={{ left: item.x - RADIUS, top: item.y - RADIUS, width: NODE, height: NODE, borderColor: node.group.color,
        color: node.group.color }}
      onClick={(event) => { event.stopPropagation(); onOpen(); }}
      onPointerDown={(event) => event.stopPropagation()}
      onPointerEnter={() => onHover(true)} onPointerLeave={() => onHover(false)}
      onFocus={() => onHover(true)} onBlur={() => onHover(false)}
      className={`absolute grid place-items-center rounded-full border-2 bg-surface transition-[opacity,box-shadow]
        hover:z-10 hover:shadow-[0_0_0_3px_var(--surface),0_0_0_5px_var(--ink-3)] focus-visible:outline-2
        focus-visible:outline-offset-2 focus-visible:outline-[var(--focus)]
        ${selected ? "z-10 shadow-[0_0_0_3px_var(--surface),0_0_0_5px_var(--focus)]" : ""}
        ${matched && !selected ? "shadow-[0_0_0_3px_var(--surface),0_0_0_5px_var(--ink)]" : ""}
        ${faded ? "opacity-25" : ""}`}>
      <Icon aria-hidden className="size-4" strokeWidth={2.25} />
      {many ? (
        <span className="absolute -right-2.5 -top-2 min-w-5 rounded-full border border-surface bg-ink px-1 text-center
          text-[0.6875rem] font-semibold leading-4 text-surface tabular-nums">
          {members.length > 99 ? "99+" : members.length}
        </span>
      ) : null}
    </button>
  );
}

/** What is under the pointer, next to it. */
function Peek({ item, width }: { item: Placed; width: number }) {
  const many = item.members.length > 1;
  const left = Math.min(Math.max(0, item.x + RADIUS + 8), Math.max(0, width - 248));
  return (
    <div aria-hidden style={{ left, top: Math.max(4, item.y - RADIUS - 8) }}
      className="pointer-events-none absolute z-20 w-60 rounded-md border border-line bg-surface px-3 py-2
        text-[0.8125rem] shadow-lg">
      <p className="font-semibold tabular-nums">
        {secondLabel.format(item.node.at)}
        {many ? `–${secondLabel.format(item.members.at(-1)!.at)}` : ""}
        <span className="font-normal text-ink-3"> · {shortDay.format(item.node.at)}</span>
      </p>
      {many ? (
        <p className="text-ink-2">{item.members.length} events close together. Click to zoom in.</p>
      ) : (
        <>
          <p className="text-ink-2">{item.node.title}</p>
          {item.node.detail && item.node.detail !== item.node.title
            ? <p className="line-clamp-2 break-words text-ink-3">{item.node.detail}</p> : null}
        </>
      )}
    </div>
  );
}

/** Everything about the node picked, and where to go from it. */
function Detail({ node, server, related, onClose, onMoment, onShowInList, onStep, onPick }: {
  node: GraphNode;
  server: string | null;
  related: GraphNode[];
  onClose: () => void;
  onMoment: (entry: TimelineEntry) => void;
  onShowInList: () => void;
  onStep: (direction: 1 | -1) => void;
  onPick: (node: GraphNode) => void;
}) {
  const { entry } = node;
  const data = entry.data;
  const Icon = node.icon;
  const where = typeof data.server === "string" ? data.server : server;
  const other = data.player as { id?: string; name?: string } | undefined;
  const caseId = typeof data.caseId === "number" ? data.caseId : null;
  const facts: [ReactNode, ReactNode][] = [["When", fullStamp.format(node.at)]];
  if (where) {
    facts.push(["Server", where]);
  }
  if (typeof data.place === "string") {
    facts.push(["Where", data.place]);
  }
  if (entry.kind === "flag" && !node.recording) {
    facts.push(["Times flagged", String(data.count ?? 1)]);
    facts.push([<span key="s" title="How suspicious the anticheat found it, on its own scale for this kind of cheat">Severity</span>,
      String(Math.round(Number(data.violations ?? 0) * 10) / 10)]);
    if (typeof data.confidence === "number") {
      facts.push(["Confidence", `${Math.round(data.confidence * 100)} %`]);
    }
    if (data.ping !== null && data.ping !== undefined) {
      facts.push(["Connection delay", `${String(data.ping)} ms`]);
    }
    if (data.experimental) {
      facts.push(["Check", "A new check that can still be wrong"]);
    }
    if (data.silent) {
      facts.push(["Counted", "No, the check is still on trial"]);
    }
  }
  if (entry.kind === "punishment") {
    if (typeof data.endsAt === "string") {
      facts.push(["Ends", formatDateTime(data.endsAt)]);
    }
    if (typeof data.source === "string") {
      facts.push(["From", data.source.toLowerCase().replace(/_/g, " ")]);
    }
  }
  if (entry.kind === "session") {
    if (typeof data.brand === "string") {
      facts.push(["Game client", `${data.brand}${typeof data.protocol === "string" ? ` ${data.protocol}` : ""}`]);
    }
    if (typeof data.via === "string") {
      facts.push(["Through", data.via]);
    }
    if (entry.detail) {
      facts.push(["Length", entry.detail]);
    }
  }
  if (typeof data.by === "string") {
    facts.push(["By", data.by]);
  }
  const said = entry.kind === "chat" || entry.kind === "command" || entry.kind === "filtered" || entry.kind === "note";
  return (
    <div className="flex flex-col gap-3 p-4">
      <div className="flex items-start gap-3">
        <span style={{ borderColor: node.group.color, color: node.group.color }}
          className="grid size-9 shrink-0 place-items-center rounded-full border-2 bg-surface">
          <Icon aria-hidden className="size-4" strokeWidth={2.25} />
        </span>
        <div className="flex min-w-0 flex-1 flex-col">
          <span className="text-[0.75rem] text-ink-3">{node.group.label}</span>
          <p className="break-words font-semibold">{node.title}</p>
        </div>
        <Button size="sm" variant="quiet" aria-label="Close" onClick={onClose} icon={<X aria-hidden className="size-4" />} />
      </div>
      {node.recording ? (
        <ul className="m-0 list-none p-0"><Recording item={node.recording} /></ul>
      ) : said && entry.detail ? (
        <p className="whitespace-pre-line break-words rounded-md bg-surface-2 px-3 py-2 text-[0.875rem]">{entry.detail}</p>
      ) : !said && entry.detail && entry.kind !== "session" ? (
        <p className="whitespace-pre-line break-words text-[0.875rem] text-ink-2">{node.detail}</p>
      ) : null}
      <Facts items={facts} />
      <p className="flex flex-wrap gap-x-3 gap-y-1 text-[0.8125rem]">
        {other?.id ? <Link to={`/players/${other.id}`} className="link">{other.name}</Link> : null}
        {caseId !== null ? <Link to={`/cases/${caseId}`} className="link">Case #{caseId}</Link> : null}
        {where && MOMENT_KINDS.has(entry.kind) ? (
          <button type="button" onClick={() => onMoment(entry)} className="link text-left">Around this moment</button>
        ) : null}
        <button type="button" onClick={onShowInList} className="link text-left">Show in the list below</button>
      </p>
      {related.length > 0 ? (
        <div className="flex flex-col gap-1">
          <p className="text-[0.75rem] font-medium text-ink-3">Belongs with</p>
          <ul className="m-0 flex list-none flex-col gap-1 p-0">
            {related.map((item) => {
              const RelatedIcon = item.icon;
              return (
                <li key={item.key}>
                  <button type="button" onClick={() => onPick(item)}
                    className="flex w-full items-center gap-2 rounded-md px-2 py-1 text-left text-[0.8125rem] hover:bg-surface-2">
                    <RelatedIcon aria-hidden className="size-4 shrink-0" style={{ color: item.group.color }} />
                    <span className="min-w-0 flex-1 truncate">{item.title}</span>
                    <span className="shrink-0 text-ink-3 tabular-nums">{shortStamp.format(item.at)}</span>
                  </button>
                </li>
              );
            })}
          </ul>
        </div>
      ) : null}
      <div className="flex items-center gap-1 border-t border-line pt-2">
        <Button size="sm" variant="quiet" onClick={() => onStep(-1)} icon={<ChevronLeft aria-hidden className="size-4" />}>
          Earlier
        </Button>
        <Button size="sm" variant="quiet" className="ml-auto" onClick={() => onStep(1)}>
          Later <ChevronRight aria-hidden className="size-4" />
        </Button>
      </div>
    </div>
  );
}
