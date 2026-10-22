import type { ReactNode } from "react";

export type Tone = "p1" | "p2" | "p3" | "p4" | "bronze" | "teal" | "good" | "neutral" | "outline";

const TONES: Record<Tone, string> = {
  p1: "bg-p1-soft text-p1",
  p2: "bg-p2-soft text-p2",
  p3: "bg-p3-soft text-p3",
  p4: "bg-p4-soft text-p4",
  bronze: "bg-bronze-soft text-bronze",
  teal: "bg-teal-soft text-teal",
  good: "bg-good-soft text-good",
  neutral: "bg-surface-2 text-ink-2",
  outline: "border border-line-strong text-ink-2",
};

/** A short label: priority, status, who has a case. Colour follows the meaning, the words carry it. */
export function Chip({ tone = "neutral", icon, title, children }: {
  tone?: Tone;
  icon?: ReactNode;
  title?: string;
  children: ReactNode;
}) {
  return (
    <span title={title} className={`inline-flex max-w-full items-center gap-1 whitespace-nowrap rounded px-1.5 py-0.5
      text-xs font-semibold ${TONES[tone]}`}>
      {icon}
      <span className="truncate">{children}</span>
    </span>
  );
}
