import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { get } from "../api/client";
import type { Factor, Priority } from "../api/types";
import { PRIORITY_NAMES } from "../lib/format";
import { ErrorNote, Loading } from "./bits";
import { Dialog, DialogActions } from "./Dialog";
import { Button } from "./Button";
import { FactorList } from "./FactorList";
import { Chip } from "./Chip";

const COLORS: Record<Priority, string> = {
  P1: "var(--p1)",
  P2: "var(--p2)",
  P3: "var(--p3)",
  P4: "var(--p4)",
};

/**
 * The eye of Argos: a case's score as an iris around a bronze pupil. The ring fills with risk plus urgency (full
 * at 100) in the colour of its priority; the priority is always written next to it, so nothing depends on colour
 * alone.
 */
export function PriorityEye({ score, priority, size = 40 }: { score: number; priority: Priority; size?: number }) {
  const stroke = size >= 64 ? 5 : 3.5;
  const radius = (size - stroke) / 2;
  const circumference = 2 * Math.PI * radius;
  const filled = Math.min(1, Math.max(0, score / 100)) * circumference;
  const center = size / 2;
  return (
    <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`} role="img"
      aria-label={`${PRIORITY_NAMES[priority]} priority, score ${score}`} className="shrink-0">
      <circle cx={center} cy={center} r={radius} fill="var(--surface)" stroke="var(--line)" strokeWidth={stroke} />
      <circle cx={center} cy={center} r={radius} fill="none" stroke={COLORS[priority]} strokeWidth={stroke}
        strokeLinecap="round" strokeDasharray={`${filled.toFixed(1)} ${circumference.toFixed(1)}`}
        transform={`rotate(-90 ${center} ${center})`} />
      <circle cx={center} cy={center} r={radius - stroke * 1.6} fill="var(--bronze-soft)" />
      <text x="50%" y="50%" dominantBaseline="central" textAnchor="middle" fill="var(--ink)"
        fontSize={size >= 64 ? size * 0.3 : size * 0.34} fontWeight={650}
        style={{ fontStretch: "90%" }}>
        {score}
      </text>
    </svg>
  );
}

const TONES = { P1: "p1", P2: "p2", P3: "p3", P4: "p4" } as const;

export function PriorityTag({ priority }: { priority: Priority }) {
  return <Chip tone={TONES[priority]}>{PRIORITY_NAMES[priority]}</Chip>;
}

/**
 * The eye with its priority. Staff allowed to see the breakdown of the score get it behind a click; it is loaded
 * only then, because every look is written to the audit log. Everyone else only sees how urgent the case is.
 */
export function PriorityBadge({ score, priority, breakdown, risk, urgency, size = 72 }: {
  score: number;
  priority: Priority;
  /** API path of the breakdown; null when the user may not see it */
  breakdown: string | null;
  risk: number;
  urgency: number;
  size?: number;
}) {
  const [open, setOpen] = useState(false);
  const factors = useQuery({
    queryKey: ["breakdown", breakdown],
    queryFn: () => get<Factor[]>(breakdown ?? ""),
    enabled: open && breakdown !== null,
    staleTime: 60_000,
  });
  const eye = <PriorityEye score={score} priority={priority} size={size} />;
  if (breakdown === null) {
    return eye;
  }
  return (
    <>
      <button type="button" onClick={() => setOpen(true)} title="Why this priority?"
        aria-label={`${PRIORITY_NAMES[priority]} priority, score ${score}. Show the score breakdown.`}
        className="shrink-0 rounded-full transition-transform duration-150 hover:scale-105">
        {eye}
      </button>
      <Dialog open={open} onClose={() => setOpen(false)} title={`${PRIORITY_NAMES[priority]} priority`}
        description={`Score ${score}: risk ${risk}, urgency ${urgency}. Risk is the likelihood that the player broke the rules;
          urgency, the need for a quick look.`}>
        {factors.isPending ? <Loading label="Working out the score…" />
          : factors.isError ? <ErrorNote error={factors.error} />
          : <FactorList factors={factors.data} />}
        <DialogActions>
          <Button onClick={() => setOpen(false)}>Close</Button>
        </DialogActions>
      </Dialog>
    </>
  );
}
