import { Check } from "lucide-react";
import { useEffect, useRef, type ReactNode } from "react";
import { Swap } from "../../kit/motion";
import { ConsoleMark } from "../../shell/mark";

export type StepKey = "servers" | "player" | "access" | "team" | "rules";

const STEPS: { key: StepKey; name: string }[] = [
  { key: "servers", name: "Servers" },
  { key: "player", name: "Your player" },
  { key: "access", name: "Your access" },
  { key: "team", name: "Team" },
  { key: "rules", name: "Rules" },
];

/**
 * All steps on one line at the side, each with what it has led to so far, and the current one beside them. Steps with
 * a `go` can be opened again.
 */
export function Guide({ step, facts, go, foot, children }: {
  /** "ready" once every step is behind. */
  step: StepKey | "ready";
  facts: Partial<Record<StepKey, ReactNode>>;
  go: Partial<Record<StepKey, () => void>>;
  foot?: ReactNode;
  children: ReactNode;
}) {
  const at = step === "ready" ? STEPS.length : STEPS.findIndex(({ key }) => key === step);
  return (
    <div className="guide">
      <aside className="guide-side">
        <span className="brand"><ConsoleMark size={26} />Argos</span>
        <nav aria-label="Setup">
          <p className="guide-where small muted">{step === "ready" ? "All steps done" : `Step ${at + 1} of ${STEPS.length}`}</p>
          <ol className="guide-steps">
            {STEPS.map(({ key, name }, index) => {
              const open = go[key];
              const inside = <><span className="guide-name">{name}</span>{facts[key] ? <span className="guide-fact">{facts[key]}</span> : null}</>;
              return (
                <li key={key} className="guide-step" data-done={index < at || undefined} aria-current={index === at ? "step" : undefined}>
                  <span className="guide-dot" aria-hidden>{index < at ? <Check size={12} strokeWidth={3} /> : null}</span>
                  {open && index !== at ? <button type="button" className="guide-text guide-open" onClick={open}>{inside}</button> : <span className="guide-text">{inside}</span>}
                </li>
              );
            })}
          </ol>
        </nav>
        {foot ? <div className="guide-foot">{foot}</div> : null}
      </aside>
      <main className="guide-main">
        <Swap id={step} className="guide-content">{children}</Swap>
      </main>
    </div>
  );
}

/** Heading of a step. Takes the focus when the button that led here is gone, so the step is read out. */
export function StepHead({ title, children }: { title: string; children?: ReactNode }) {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    window.scrollTo(0, 0);
    if (document.activeElement === document.body) {
      heading.current?.focus({ preventScroll: true });
    }
  }, [title]);
  return (
    <div className="stack gap-2">
      <title>{`${title} - Argos`}</title>
      <h1 ref={heading} tabIndex={-1} className="page-title guide-title">{title}</h1>
      {children ? <div className="soft">{children}</div> : null}
    </div>
  );
}
