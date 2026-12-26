import { ChevronLeft, ChevronRight, ZoomIn, ZoomOut } from "lucide-react";
import { useEffect, useEffectEvent, useMemo, useRef, useState, type KeyboardEvent, type PointerEvent, type ReactNode, type RefObject } from "react";
import type { TimelineEntry } from "../core/contract";
import { clockMinutes, clockTime, dayName, moment, span } from "../core/time";
import { names, text } from "../core/words";
import { IconButton } from "./button";
import { LANES, iconOf, laneOf, shortly, toneOf, weightOf, type LaneKey } from "./lanes";
import { m, travel } from "./motion";
import {
  DAY, between, gather, isClosest, isSign, moved, presenceOf, serversIn, stack, ticksOf, zoomed, type Bin, type Pin, type Presence, type Stretch,
} from "./traceDraw";

/*
 * The trace: everything Argos knows about a player over time. On top stand reports and what staff did, as signs; below them
 * columns say how much the anticheat flagged and how much the player did, and a band at the foot says where they were. Reading
 * down shows what happened together, which is what a case is decided on. Pressing or dragging picks a time for the story below;
 * the wheel with Ctrl, the keys and the buttons above it go closer and further away.
 */

const SIGNS = 34;
const CAPTION = 18;
const HEADROOM = 14;
const FLAGS = 58;
const DOINGS = 32;
const SPACE = 10;
const BAND = 22;
const AXIS = 20;

interface Target {
  key: string;
  /** The range it was pointed at in; it means nothing in another one. */
  view: string;
  from: number;
  to: number;
  entries: TimelineEntry[];
  sign: boolean;
}

const perStep = (step: number) => `per ${span(step / 1000).replace(/^1 (?=\D)/, "").replace(/^h$/, "hour").replace(/^min$/, "minute").replace(/^s$/, "second")}`;

function stretchText({ from, to, sign }: Target, step: number): string {
  if (sign) {
    return moment(from) === moment(to) ? moment(from) : `${moment(from)} to ${dayName(from) === dayName(to) ? clockMinutes(to) : moment(to)}`;
  }
  if (step >= DAY) {
    return step === DAY ? dayName(from) : `${dayName(from)} to ${dayName(to - 1)}`;
  }
  return step < 60_000 ? `${clockTime(from)} to ${clockTime(to)}` : `${moment(from)} to ${clockMinutes(to)}`;
}

/** The stretch to draw. It goes over to a new one, so that one sees where one ends up, but starts in place in another view. */
function useWay(range: Stretch, view: string): Stretch {
  const [way, setWay] = useState({ view, from: range, to: range, part: 1 });
  const at = between(way.from, way.to, way.part);
  if (way.view !== view) {
    setWay({ view, from: range, to: range, part: 1 });
  } else if (way.to !== range) {
    setWay({ view, from: at, to: range, part: 0 });
  }
  const { to, part } = way;
  const start = useEffectEvent(() => (part < 1 ? travel((next) => setWay((before) => ({ ...before, part: next }))) : undefined));
  useEffect(() => start(), [to, view]);
  return at;
}

export function Trace({ plot, view, entries, visits, range, widest, onRange, counts, lanes, onLanes, selection, onSelect, pointed, about, children }: {
  /** The diagram itself, which takes the keys. */
  plot: RefObject<HTMLDivElement | null>;
  /** Which range was picked; the drawing appears anew when it is another one, not when time moves on or someone zooms. */
  view: string;
  entries: TimelineEntry[];
  visits: Presence[];
  range: Stretch;
  /** How far one can zoom out and move. */
  widest: Stretch;
  /** Someone zoomed or moved; null goes back to the range that was picked. */
  onRange: (range: Stretch | null) => void;
  /** How much there is per lane in this range. */
  counts: Record<LaneKey, number>;
  /** The lanes to show; none means all of them. */
  lanes: ReadonlySet<LaneKey>;
  onLanes: (lanes: ReadonlySet<LaneKey>) => void;
  selection: Stretch | null;
  onSelect: (selection: Stretch | null) => void;
  /** A moment to show, of the line someone points at below. */
  pointed: number | null;
  /** Whose trace it is, for people who cannot see it. */
  about: string;
  /** What the range is picked with, beside the buttons that zoom in it. */
  children: ReactNode;
}) {
  const [width, setWidth] = useState(0);
  const [hovered, setHover] = useState<Target | null>(null);
  const hover = hovered?.view === view ? hovered : null;
  const [drag, setDrag] = useState<Stretch | null>(null);
  const start = useRef<number | null>(null);

  const partAt = (x: number) => {
    const box = plot.current!.getBoundingClientRect();
    return Math.min(1, Math.max(0, (x - box.left) / box.width));
  };
  const look = (next: Stretch | null) => {
    setHover(null);
    onRange(next);
  };
  /** Around what was picked, as long as that is in sight. */
  const zoom = (factor: number) => {
    const picked = selection ? ((selection[0] + selection[1]) / 2 - range[0]) / (range[1] - range[0]) : 0.5;
    look(zoomed(range, factor, picked >= 0 && picked <= 1 ? picked : 0.5, widest));
  };
  // The wheel alone still scrolls the page. Pinching on a touchpad arrives as a wheel with Ctrl.
  const turn = useEffectEvent((event: WheelEvent) => {
    const sideways = event.shiftKey ? event.deltaX || event.deltaY : event.deltaX;
    if (event.ctrlKey || event.metaKey) {
      event.preventDefault();
      look(zoomed(range, 2 ** Math.min(0.5, Math.max(-0.5, event.deltaY / 100)), partAt(event.clientX), widest));
    } else if (event.shiftKey || Math.abs(event.deltaX) > Math.abs(event.deltaY)) {
      event.preventDefault();
      look(moved(range, sideways / Math.max(1, width), widest));
    }
  });

  useEffect(() => {
    const element = plot.current;
    if (!element) {
      return;
    }
    const observer = new ResizeObserver(([box]) => box && setWidth(Math.floor(box.contentRect.width)));
    observer.observe(element);
    // React listens without a way to keep the page from zooming.
    const listen = (event: WheelEvent) => turn(event);
    element.addEventListener("wheel", listen, { passive: false });
    return () => {
      observer.disconnect();
      element.removeEventListener("wheel", listen);
    };
  }, [plot]);

  const [from, to] = useWay(range, view);
  // A row nobody has anything in is left out, for every range alike, so nothing jumps when another one is chosen.
  const rows = useMemo(() => ({
    signs: entries.some(isSign),
    flags: entries.some(({ kind }) => kind === "flag"),
    silent: entries.some(({ kind, data }) => kind === "flag" && data.silent === true),
    doings: entries.some((entry) => !isSign(entry) && (laneOf(entry.kind) === "talk" || laneOf(entry.kind) === "game")),
  }), [entries]);
  const flagsAt = rows.signs ? SIGNS + SPACE : 0;
  const doingsAt = flagsAt + (rows.flags ? CAPTION + HEADROOM + FLAGS + SPACE : 0);
  const bandAt = doingsAt + (rows.doings ? CAPTION + HEADROOM + DOINGS + SPACE : 0);
  const foot = bandAt + BAND;

  const drawing = useMemo(() => {
    if (width === 0) {
      return null;
    }
    const all: Stretch = [from, to];
    const found = gather(entries, all, width);
    return {
      ...found,
      flags: stack(found.bins.values(), all, width, FLAGS, ({ loud, silent }) => [loud, silent]),
      doings: stack(found.bins.values(), all, width, DOINGS, ({ talk, game }) => [talk, game]),
      presence: presenceOf(visits, all, width, BAND),
      ticks: ticksOf(all, width),
    };
  }, [entries, visits, from, to, width]);

  const place = (at: number) => Math.min(width, Math.max(0, ((at - from) / (to - from)) * width));
  const off = (lane: LaneKey) => (lanes.size > 0 && !lanes.has(lane)) || undefined;

  const momentAt = (event: PointerEvent) => from + partAt(event.clientX) * (to - from);
  const binAt = (at: number): Bin => {
    const { startOf, step, bins } = drawing!;
    const first = startOf(at);
    return bins.get(first) ?? { from: first, to: first + step, loud: 0, silent: 0, talk: 0, game: 0, entries: [] };
  };
  const targetAt = (event: PointerEvent): Target => {
    const box = plot.current!.getBoundingClientRect();
    const x = event.clientX - box.left;
    const pin = rows.signs && event.clientY - box.top < SIGNS ? drawing!.pins.find((one) => Math.abs(one.x - x) <= 14) : undefined;
    if (pin) {
      return { key: `sign ${pin.from}`, view, from: pin.from, to: pin.to, entries: pin.entries, sign: true };
    }
    const bin = binAt(momentAt(event));
    return { key: `bin ${bin.from}`, view, from: bin.from, to: bin.to, entries: bin.entries, sign: false };
  };
  /** Whole columns, because that is what one sees and points at. */
  const whole = (a: number, b: number): Stretch => [binAt(Math.min(a, b)).from, binAt(Math.max(a, b)).to - 1];

  const down = (event: PointerEvent) => {
    if (event.button !== 0 || !drawing) {
      return;
    }
    event.currentTarget.setPointerCapture(event.pointerId);
    start.current = momentAt(event);
    setDrag(null);
  };
  const move = (event: PointerEvent) => {
    if (!drawing) {
      return;
    }
    const at = momentAt(event);
    const target = targetAt(event);
    setHover((before) => (before?.key === target.key && before.view === view && before.entries === target.entries ? before : target));
    if (start.current !== null && (drag || Math.abs(place(at) - place(start.current)) > 4)) {
      setDrag(whole(start.current, at));
    }
  };
  const up = (event: PointerEvent) => {
    if (start.current === null) {
      return;
    }
    if (drag) {
      onSelect(drag);
    } else {
      // Pressing a column or a sign picks its time; pressing it again, or where nothing happened, lets go.
      const target = targetAt(event);
      const next = whole(target.from, target.sign ? target.to : target.from);
      onSelect(target.entries.length === 0 || (selection?.[0] === next[0] && selection[1] === next[1]) ? null : next);
    }
    start.current = null;
    setDrag(null);
  };
  const cancel = () => {
    start.current = null;
    setDrag(null);
  };
  const key = (event: KeyboardEvent) => {
    if (event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }
    if (event.key === "Escape" && selection) {
      event.stopPropagation();
      onSelect(null);
    } else if (event.key === "+" || event.key === "=") {
      zoom(1 / 2);
    } else if (event.key === "-") {
      zoom(2);
    } else if (event.key === "0") {
      look(null);
    } else if ((event.key === "ArrowLeft" || event.key === "ArrowRight") && drawing) {
      event.preventDefault();
      const by = event.key === "ArrowLeft" ? -drawing.step : drawing.step;
      if (!selection) {
        // Starts where something happened last.
        const last = Math.max(...drawing.bins.keys());
        onSelect(Number.isFinite(last) ? whole(last, last) : null);
        return;
      }
      const [a, b] = selection;
      const next: Stretch = event.shiftKey ? [a, Math.max(a + drawing.step - 1, b + by)] : [a + by, b + by];
      if (next[1] > from && next[0] < to && next[1] < to + drawing.step) {
        onSelect(next);
      }
    }
  };
  const flip = (lane: LaneKey) => {
    const next = new Set(lanes);
    if (!next.delete(lane)) {
      next.add(lane);
    }
    // All of them is the same as none.
    onLanes(next.size === LANES.length ? new Set() : next);
  };

  const shown = drag ?? selection;
  const stems = drawing && drawing.pins.length <= 14 ? drawing.pins : [];
  return (
    <div className="trace">
      <div className="filters">
        {children}
        <div className="row gap-1 end" role="group" aria-label="Zoom and move">
          <IconButton label="Earlier" icon={ChevronLeft} disabled={range[0] <= widest[0]} onClick={() => look(moved(range, -1 / 2, widest))} />
          <IconButton label="Zoom out" icon={ZoomOut} disabled={range[0] <= widest[0] && range[1] >= widest[1]} onClick={() => zoom(2)} />
          <IconButton label="Zoom in" icon={ZoomIn} disabled={isClosest(range)} onClick={() => zoom(1 / 2)} />
          <IconButton label="Later" icon={ChevronRight} disabled={range[1] >= widest[1]} onClick={() => look(moved(range, 1 / 2, widest))} />
        </div>
      </div>
      <div
        ref={plot}
        className="trace-plot"
        style={{ minHeight: foot + AXIS }}
        role="group"
        tabIndex={0}
        aria-label={`${about} between ${moment(range[0])} and ${moment(range[1])}. Left and right arrow keys pick a stretch of time, with Shift they widen it, Escape clears it. Plus and minus zoom, 0 goes back. The events are listed below.`}
        onPointerDown={down}
        onPointerMove={move}
        onPointerUp={up}
        onPointerCancel={cancel}
        onPointerLeave={() => setHover(null)}
        onKeyDown={key}
      >
        {hover && !drag && !hover.sign ? (
          <div className="trace-focus" style={{ left: place(hover.from), width: Math.max(2, place(hover.to) - place(hover.from)), height: foot }} />
        ) : null}
        {drawing ? (
          <div key={view} className="trace-drawing">
            <svg width={width} height={foot + AXIS} aria-hidden>
              {drawing.ticks.map((at) => <path key={at} d={`M${Math.round(place(at)) + 0.5} 0v${foot}`} className="trace-grid" />)}
              {stems.map((pin) => (
                <path key={pin.from} d={`M${Math.round(pin.x) + 0.5} ${SIGNS - 4}V${bandAt}`} className="trace-stem" data-tone={toneOf(pin.lead)}
                  data-off={pin.entries.every(({ kind }) => off(laneOf(kind))) || undefined} />
              ))}
              {rows.flags ? (
                <g transform={`translate(0 ${flagsAt + CAPTION + HEADROOM + FLAGS})`} data-off={off("anticheat")}>
                  <text y={-FLAGS - HEADROOM - 5} className="trace-caption">Anticheat flags {perStep(drawing.step)}{rows.silent ? ", silent ones in grey" : ""}</text>
                  <path d={`M0 0.5h${width}`} className="trace-rule" />
                  <Columns paths={drawing.flags.paths} looks={["trace-high", "trace-soft"]} />
                  <Peak peak={drawing.flags.peak} height={FLAGS} width={width} />
                </g>
              ) : null}
              {rows.doings ? (
                <g transform={`translate(0 ${doingsAt + CAPTION + HEADROOM + DOINGS})`}>
                  <text y={-DOINGS - HEADROOM - 5} className="trace-caption">Chat and game {perStep(drawing.step)}</text>
                  <path d={`M0 0.5h${width}`} className="trace-rule" />
                  <Columns paths={drawing.doings.paths} looks={["trace-talk", "trace-game"]} off={[off("talk"), off("game")]} />
                  <Peak peak={drawing.doings.peak} height={DOINGS} width={width} />
                </g>
              ) : null}
              <g transform={`translate(0 ${bandAt})`} data-off={off("online")}>
                <rect width={width} height={BAND} rx={4} className="trace-track" />
                <path d={drawing.presence.bars} className="trace-online" />
                <path d={drawing.presence.cuts} className="trace-cut" />
                {drawing.presence.names.map(({ server, x }) => <text key={`${server}-${x}`} x={x + 8} y={BAND / 2 + 4} className="trace-server">{server}</text>)}
              </g>
              {drawing.ticks.map((at) => {
                const x = place(at);
                const label = to - from > 3 * DAY || new Date(at).getHours() + new Date(at).getMinutes() === 0 ? dayName(at) : clockMinutes(at);
                // Beside its line, on the left of it where the drawing ends.
                const fits = x + 4 + label.length * 7 < width;
                return <text key={at} x={fits ? x + 4 : x - 4} y={foot + 15} textAnchor={fits ? "start" : "end"} className="trace-tick">{label}</text>;
              })}
            </svg>
            {drawing.pins.map((pin) => <Sign key={pin.from} pin={pin} on={hover?.key === `sign ${pin.from}`} off={pin.entries.every(({ kind }) => off(laneOf(kind)))} />)}
          </div>
        ) : null}
        {shown ? (
          <>
            <div className="trace-veil" style={{ left: 0, width: place(shown[0]), height: foot }} />
            <div className="trace-veil" style={{ left: place(shown[1]), right: 0, height: foot }} />
            <div className="trace-selection" style={{ left: place(shown[0]), width: Math.max(2, place(shown[1]) - place(shown[0])), height: foot }} />
          </>
        ) : null}
        {!hover && pointed !== null && pointed >= from && pointed <= to ? (
          <div className="trace-hair" style={{ transform: `translateX(${place(pointed)}px)`, height: foot }} />
        ) : null}
        {hover && !drag && drawing ? <Readout target={hover} step={drawing.step} visits={visits} x={place((hover.from + hover.to) / 2)} width={width} /> : null}
      </div>
      <div className="trace-key" role="group" aria-label="Show only">
        {LANES.map(({ key: lane, label, icon: Icon }) => (
          <button key={lane} type="button" className="chip" aria-pressed={lanes.has(lane)} data-off={off(lane)} onClick={() => flip(lane)}>
            <Icon size={14} className={`trace-key-${lane}`} aria-hidden />
            {label}
            <span className="num muted">{counts[lane].toLocaleString("en")}</span>
          </button>
        ))}
      </div>
    </div>
  );
}

/** Rise from their line when a range opens. */
function Columns({ paths, looks, off = [] }: { paths: [string, string]; looks: [string, string]; off?: (true | undefined)[] }) {
  return (
    <m.g initial={{ scaleY: 0 }} animate={{ scaleY: 1 }} transition={{ duration: 0.45, ease: [0.2, 0.8, 0.2, 1] }} style={{ originY: 1 }}>
      {paths.map((d, index) => (d ? <path key={index} d={d} className={looks[index]} data-off={off[index]} /> : null))}
    </m.g>
  );
}

/** The highest column says how high it is, which gives all the others their measure. */
function Peak({ peak, height, width }: { peak: { x: number; value: number } | null; height: number; width: number }) {
  // Where everything happened once, the columns need no measure.
  if (!peak || peak.value === 1) {
    return null;
  }
  const label = peak.value.toLocaleString("en");
  const half = label.length * 3.6;
  return <text x={Math.min(width - half, Math.max(half, peak.x))} y={-height - 4} textAnchor="middle" className="trace-peak">{label}</text>;
}

function Sign({ pin, on, off }: { pin: Pin; on: boolean; off: boolean }) {
  const Icon = iconOf(pin.lead.kind);
  return (
    <span className="trace-sign" data-tone={toneOf(pin.lead)} data-on={on || undefined} data-off={off || undefined} style={{ left: pin.x }} aria-hidden>
      <Icon size={14} />
      {pin.entries.length > 1 ? <span className="trace-sign-count">{pin.entries.length > 99 ? "99+" : pin.entries.length}</span> : null}
    </span>
  );
}

const MOST = 4;

/** What is in the column or sign under the pointer. */
function Readout({ target, step, visits, x, width }: { target: Target; step: number; visits: Presence[]; x: number; width: number }) {
  const lines = useMemo(() => {
    const found = new Map<string, { entry: TimelineEntry; label: string; count: number }>();
    for (const entry of target.entries) {
      const lane = laneOf(entry.kind);
      const label = isSign(entry) ? shortly(entry) : lane === "anticheat" ? text(entry.data.check) ?? "Flags" : lane === "talk" ? "Chat and commands" : "Game events";
      const line = found.get(label);
      if (line) {
        line.count += weightOf(entry);
      } else {
        found.set(label, { entry, label, count: weightOf(entry) });
      }
    }
    return [...found.values()].sort((a, b) => Number(isSign(b.entry)) - Number(isSign(a.entry)) || b.count - a.count);
  }, [target.entries]);
  const servers = serversIn(visits, [target.from, target.to]);
  const online = visits.some((visit) => visit.to >= target.from && visit.from <= target.to);
  return (
    <div className="trace-readout" data-side={x > width / 2 ? "left" : "right"} style={{ left: x }}>
      <p className="strong">{stretchText(target, step)}</p>
      <p className="muted">{servers.length ? `on ${names(servers)}` : online ? "online" : "offline"}</p>
      {lines.length ? (
        <ul>
          {lines.slice(0, MOST).map(({ entry, label, count }) => {
            const Icon = iconOf(entry.kind);
            return (
              <li key={label}>
                <Icon size={14} className={isSign(entry) ? `tone-sign-${toneOf(entry)}` : `trace-key-${laneOf(entry.kind)}`} aria-hidden />
                <span>{label}</span>
                {count > 1 || !isSign(entry) ? <span className="num end">{count.toLocaleString("en")}</span> : null}
              </li>
            );
          })}
          {lines.length > MOST ? <li className="muted">and {lines.length - MOST} more</li> : null}
        </ul>
      ) : null}
    </div>
  );
}
