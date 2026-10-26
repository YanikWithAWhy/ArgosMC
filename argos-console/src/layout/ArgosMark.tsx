import type { CSSProperties } from "react";

/**
 * The Argos mark: a peacock feather. In the myth Hera set the hundred eyes of Argos, the watchman who never slept,
 * into the peacock's tail; the eye on the feather is his. Line art on a 64-unit grid, after a real feather: barbs
 * leave the quill at a steep angle, long and loose below the eye and dense around it, where their tips stand out as
 * a soft fringe; the eye has layers of teal, bronze and teal around a dark centre.
 *
 * Animated, it draws itself line by line, as on the welcome page of the setup: the quill, the barbs below the eye
 * from the base up, the eye from the outside in, and last the fringe of barbs coming out from behind the eye.
 * Without animation it is simply there.
 */

interface Stroke {
  d: string;
  color: string;
  width: number;
  /** When the stroke starts drawing, in milliseconds */
  delay: number;
  faint?: boolean;
}

const CX = 32;
const CY = 18;
const BARB_ROWS = 26;
/** How far the fringe of barb tips reaches around the eye, whose outer layer is 11 by 12.5. */
const FRINGE_RX = 13.6;
const FRINGE_RY = 14.6;
const round = (n: number) => Math.round(n * 100) / 100;

/** An egg-shaped layer of the eye, round at the top. */
function egg(rx: number, ry: number, dy: number): string {
  const y = CY + dy;
  return `M${CX} ${round(y - ry)} C${round(CX + rx * 1.05)} ${round(y - ry)} ${round(CX + rx * 1.05)} ${round(y + ry * 0.45)} `
    + `${CX} ${round(y + ry)} C${round(CX - rx * 1.05)} ${round(y + ry * 0.45)} ${round(CX - rx * 1.05)} ${round(y - ry)} `
    + `${CX} ${round(y - ry)} Z`;
}

function strokes(): Stroke[] {
  const teal = "var(--teal)";
  const list: Stroke[] = [{ d: "M32 63 C32.3 50 32.2 38 32 27", color: teal, width: 1.5, delay: 150 }];
  let fringeRow = 0;
  for (let row = 0; row < BARB_ROWS; row++) {
    const t = row / (BARB_ROWS - 1);
    const y = 60 - t * 54;
    const belowEye = y > CY + 10;
    // The barbs below the eye grow up the quill first; those behind the eye come out from under it once it is
    // drawn and filled, so nothing shows through where the eye will be.
    const delay = belowEye ? 400 + row * 45 : 2150 + fringeRow++ * 40;
    for (const side of [-1, 1]) {
      let end: [number, number];
      if (belowEye) {
        // Below the eye: loose and narrower than the eye, short at the base and longest just under it.
        const length = 2 + Math.sin(Math.min(1, (60 - y) / 32) * Math.PI * 0.5) * 10;
        const angle = (36 * Math.PI) / 180;
        end = [CX + side * length * Math.sin(angle), y - length * Math.cos(angle)];
      } else {
        // Around the eye the tips end just past its edge, a soft fringe, never above the eye's top.
        const tipY = Math.max(y - 4, CY - FRINGE_RY + 0.6);
        const across = Math.sqrt(Math.max(0, 1 - ((tipY - CY) / FRINGE_RY) ** 2));
        end = [CX + side * FRINGE_RX * across, tipY];
      }
      // Nearly straight, sagging a little under their own weight.
      const bend = [CX + (end[0] - CX) * 0.5, (y + end[1]) / 2 + 0.9];
      list.push({ d: `M32 ${round(y)} Q${round(bend[0]!)} ${round(bend[1]!)} ${round(end[0])} ${round(end[1])}`,
        color: teal, width: 0.8, delay, faint: true });
    }
  }
  list.push(
    { d: egg(11, 12.5, 0), color: teal, width: 1.5, delay: 1050 },
    { d: egg(8.2, 9.6, -0.4), color: "var(--bronze)", width: 1.7, delay: 1350 },
    { d: egg(5.6, 6.8, -0.9), color: teal, width: 1.4, delay: 1600 },
  );
  return list;
}

const STROKES = strokes();
const OUTER = egg(11, 12.5, 0);
const INNER = egg(5.6, 6.8, -0.9);
/** The dark centre of the eye, a small egg like the layers around it. */
const CENTRE = egg(3.1, 3.7, -1.6);

/** Deep blue-green as on a real feather, dark in light and dark themes alike. */
const CENTRE_COLOUR = "color-mix(in srgb, var(--teal) 28%, #06121a)";

/** One feather, quill at 32,63; drawing starts `offset` milliseconds later than the mark's own timing. */
function Feather({ transform, offset = 0 }: { transform: string; offset?: number }) {
  const barbs = STROKES.slice(0, -3);
  const eye = STROKES.slice(-3);
  const timing = (at: number) => ({ "--mark-delay": `${at + offset}ms` }) as CSSProperties;
  const path = (stroke: Stroke, index: number) => (
    <path key={index} d={stroke.d} stroke={stroke.color} strokeWidth={stroke.width} pathLength={1}
      strokeOpacity={stroke.faint ? 0.55 : undefined} className="mark-stroke" style={timing(stroke.delay)} />
  );
  return (
    <g transform={transform} style={{ "--mark-offset": `${offset}ms` } as CSSProperties}>
      {barbs.map(path)}
      {/* The eye covers the barbs behind it once it is drawn. */}
      <path d={OUTER} fill="var(--teal-soft)" className="mark-fill" stroke="none" />
      {/* Turquoise around the centre, so the dark centre stands out in both themes. */}
      <path d={INNER} fill="var(--teal)" fillOpacity={0.45} className="mark-fill" stroke="none" />
      {eye.map((stroke, index) => path(stroke, barbs.length + index))}
      <path d={CENTRE} fill={CENTRE_COLOUR} className="mark-pupil" />
    </g>
  );
}

/** Angle, size and sideways shift of each feather of the fan, drawn in this order; the middle one lies on top. */
const FAN: [number, number, number][] = [[-26, 0.6, -3], [22, 0.6, 3], [-3, 0.74, 0]];
/** How much later each next feather of the fan starts drawing. */
const FAN_STAGGER = 280;

/**
 * @param fan three feathers fanned out from one quill, the middle one taller, as on the welcome page of the setup;
 *     otherwise the single feather
 */
export function ArgosMark({ className = "", animated = false, fan = false }: {
  className?: string;
  animated?: boolean;
  fan?: boolean;
}) {
  return (
    <svg viewBox="0 0 64 64" aria-hidden className={`${animated ? "mark-draw" : ""} ${className}`} fill="none"
      strokeLinecap="round" strokeLinejoin="round">
      {fan ? FAN.map(([angle, size, shift], index) => (
        <Feather key={index} offset={index * FAN_STAGGER}
          transform={`translate(${32 + shift} 62) rotate(${angle}) scale(${size}) translate(-32 -63)`} />
      )) : (
        // Barely tilted: more, and the barbs on one side lie flat while the others stand up.
        <Feather transform="rotate(-6 32 34)" />
      )}
    </svg>
  );
}
