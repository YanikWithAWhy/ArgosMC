import { AnimatePresence, LazyMotion, MotionConfig, animate, type Transition } from "motion/react";
import * as m from "motion/react-m";
import { useEffect, useRef, type ReactNode } from "react";

// One set of timings for everything that moves, the same as in style/tokens.css. Movement always shows a cause:
// something was opened, moved up, was decided. Nothing loops except what says "still loading".

export { m, AnimatePresence };

export const arrive: Transition = { duration: 0.3, ease: [0.2, 0.8, 0.2, 1] };
export const move: Transition = { duration: 0.19, ease: [0.2, 0.8, 0.2, 1] };
export const leave: Transition = { duration: 0.13, ease: [0.4, 0, 1, 1] };
/** For things that change place: rows of a queue, the marker of a menu. */
export const settle: Transition = { type: "spring", stiffness: 520, damping: 46, mass: 0.9 };

const features = () => import("./motionFeatures").then((module) => module.default);

export function MotionRoot({ still, children }: { still: boolean; children: ReactNode }) {
  return (
    <LazyMotion features={features} strict>
      <MotionConfig reducedMotion={still ? "always" : "user"} transition={move}>{children}</MotionConfig>
    </LazyMotion>
  );
}

/** Content that opens below what was pressed, and closes again. */
export function Reveal({ show, children, className }: { show: boolean; children: ReactNode; className?: string }) {
  return (
    <AnimatePresence initial={false}>
      {show ? (
        <m.div
          key="reveal"
          className={className}
          style={{ overflow: "clip", overflowClipMargin: 4 }}
          initial={{ height: 0, opacity: 0 }}
          animate={{ height: "auto", opacity: 1, transition: arrive }}
          exit={{ height: 0, opacity: 0, transition: leave }}
        >
          {children}
        </m.div>
      ) : null}
    </AnimatePresence>
  );
}

/** Swaps one piece of content for another in the same place. `id` says when it is another one. */
export function Swap({ id, children, className }: { id: string | number; children: ReactNode; className?: string }) {
  return (
    <AnimatePresence mode="wait" initial={false}>
      <m.div
        key={id}
        className={className}
        initial={{ opacity: 0, y: 4 }}
        animate={{ opacity: 1, y: 0, transition: move }}
        exit={{ opacity: 0, transition: { ...leave, duration: 0.08 } }}
      >
        {children}
      </m.div>
    </AnimatePresence>
  );
}

/** An icon that turns into another one in the same place. */
export function Turn({ id, children }: { id: string; children: ReactNode }) {
  return (
    <span className="turn" aria-hidden>
      <AnimatePresence initial={false} mode="wait">
        <m.span key={id} initial={{ scale: 0.6, opacity: 0 }} animate={{ scale: 1, opacity: 1 }}
          exit={{ scale: 0.6, opacity: 0, transition: { duration: 0.06 } }} transition={move}>
          {children}
        </m.span>
      </AnimatePresence>
    </span>
  );
}

const calm = window.matchMedia("(prefers-reduced-motion: reduce)");
/** What is moved by hand has to ask for itself whether it may move. */
const isStill = () => calm.matches || document.documentElement.dataset.motion === "reduce";

/** Says how far it is on the way from 0 to 1, for a drawing that goes from one state to another. Gives back how to stop it. */
export function travel(onWay: (part: number) => void): () => void {
  if (isStill()) {
    onWay(1);
    return () => undefined;
  }
  const running = animate(0, 1, { ...arrive, onUpdate: onWay });
  return () => running.stop();
}

const whole = new Intl.NumberFormat("en");

/** A number that counts to its new value when it changes, so a change that came in by itself is noticed. */
export function Count({ value }: { value: number }) {
  const element = useRef<HTMLSpanElement>(null);
  const shown = useRef(value);
  useEffect(() => {
    const target = element.current;
    if (!target || shown.current === value) {
      return;
    }
    const running = animate(shown.current, value, {
      ...arrive,
      duration: isStill() ? 0 : 0.5,
      onUpdate: (now) => {
        shown.current = now;
        target.textContent = whole.format(Math.round(now));
      },
      onComplete: () => {
        shown.current = value;
        target.textContent = whole.format(value);
      },
    });
    return () => running.stop();
  }, [value]);
  return <span ref={element}>{whole.format(value)}</span>;
}
