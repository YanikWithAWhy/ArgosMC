import type { ReactNode } from "react";

/** A setting that is on or off, as a switch with its label and help text. */
export function Toggle({ label, hint, on, onChange }: {
  label: ReactNode;
  hint: ReactNode;
  on: boolean;
  onChange: (on: boolean) => void;
}) {
  return (
    <label className="flex cursor-pointer items-center justify-between gap-4 rounded-md px-1 py-2 hover:bg-surface-2">
      <span className="flex flex-col">
        <span className="font-medium">{label}</span>
        <span className="text-[0.8125rem] text-ink-3">{hint}</span>
      </span>
      <input type="checkbox" role="switch" checked={on} onChange={(event) => onChange(event.target.checked)}
        className="peer sr-only" />
      <span aria-hidden className={`switch peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2
        peer-focus-visible:outline-[var(--focus)] ${on ? "switch-on" : ""}`}>
        <span className="switch-knob" />
      </span>
    </label>
  );
}
