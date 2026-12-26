import type { ReactNode } from "react";
import { m } from "../../kit/motion";
import { ConsoleMark } from "../../shell/mark";

const LANES = 14;
const WIDTH = 720;
const MEETING = 432;

/** The same picture every time: marks scattered over the lanes, and one moment where they all line up. */
const marks = (() => {
  let seed = 20260;
  const next = () => {
    seed = (seed * 16_807) % 2_147_483_647;
    return seed / 2_147_483_647;
  };
  return Array.from({ length: LANES }, () => {
    const path: string[] = [];
    for (let x = next() * 30; x < WIDTH; x += 14 + next() * 74) {
      const width = next() > 0.8 ? 24 + next() * 60 : 4;
      if (x + width < MEETING - 18 || x > MEETING + 22) {
        path.push(`M${x.toFixed(0)} 0h${width.toFixed(0)}v12h-${width.toFixed(0)}z`);
      }
    }
    return path.join("");
  });
})();

/** Where someone stands in what takes a few steps. */
export function Steps({ names, at, label = "Steps" }: { names: string[]; at: number; label?: string }) {
  return (
    <ol className="steps" aria-label={label}>
      {names.map((name, index) => (
        <li key={name} aria-current={index === at ? "step" : undefined} data-done={index < at || undefined}>{name}</li>
      ))}
    </ol>
  );
}

/** Pages before the login: what to do on the left, the Console's trace drawing itself once on the right. */
export function Scene({ title, about, children }: { title: string; about?: ReactNode; children: ReactNode }) {
  return (
    <div className="scene">
      <main className="scene-side">
        <title>{`${title} - Argos`}</title>
        <span className="brand"><ConsoleMark size={26} />Argos</span>
        <div className="scene-content">
          <div className="stack gap-2">
            <h1 className="page-title">{title}</h1>
            {about ? <div className="soft">{about}</div> : null}
          </div>
          {children}
        </div>
      </main>
      <div className="scene-trace" aria-hidden>
        {marks.map((path, lane) => (
          <m.div key={lane} className="scene-lane"
            initial={{ clipPath: "inset(0 100% 0 0)" }} animate={{ clipPath: "inset(0 0% 0 0)" }}
            transition={{ duration: 1.1, delay: lane * 0.035, ease: [0.3, 0.7, 0.2, 1] }}>
            <svg viewBox={`0 0 ${WIDTH} 12`} preserveAspectRatio="none"><path d={path} /></svg>
          </m.div>
        ))}
        <m.div className="scene-meeting" initial={{ scaleY: 0, opacity: 0 }} animate={{ scaleY: 1, opacity: 1 }}
          transition={{ duration: 0.6, delay: 1, ease: [0.2, 0.8, 0.2, 1] }} />
      </div>
    </div>
  );
}
