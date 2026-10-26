import { useId, useRef, type KeyboardEvent, type ReactNode } from "react";
import { useSearchParams } from "react-router";

export interface Tab {
  id: string;
  label: string;
  /** A small count after the label, e.g. open punishments; nothing for 0 or null */
  count?: number | null;
}

/**
 * Splits a long page into parts. The chosen tab is in the address, so a link or the back button lands on it;
 * the arrow keys move between tabs, as screen reader users expect.
 */
export function useTab(tabs: Tab[], param = "tab"): [string, (id: string) => void] {
  const [params, setParams] = useSearchParams();
  const wanted = params.get(param);
  const current = tabs.some((tab) => tab.id === wanted) ? wanted! : tabs[0]!.id;
  function choose(id: string) {
    const next = new URLSearchParams(params);
    if (id === tabs[0]!.id) {
      next.delete(param);
    } else {
      next.set(param, id);
    }
    setParams(next, { replace: true, preventScrollReset: true });
  }
  return [current, choose];
}

export function Tabs({ tabs, current, onChange, label, children }: {
  tabs: Tab[];
  current: string;
  onChange: (id: string) => void;
  label: string;
  children: ReactNode;
}) {
  const prefix = useId();
  const list = useRef<HTMLDivElement>(null);

  function onKeyDown(event: KeyboardEvent) {
    const index = tabs.findIndex((tab) => tab.id === current);
    const step = event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0;
    const goal = event.key === "Home" ? 0 : event.key === "End" ? tabs.length - 1
      : step === 0 ? -1 : (index + step + tabs.length) % tabs.length;
    if (goal < 0) {
      return;
    }
    event.preventDefault();
    onChange(tabs[goal]!.id);
    list.current?.querySelectorAll<HTMLButtonElement>("[role=tab]")[goal]?.focus();
  }

  return (
    <div className="flex min-w-0 flex-col gap-5">
      <div ref={list} role="tablist" aria-label={label} onKeyDown={onKeyDown}
        className="-mx-1 flex gap-1 overflow-x-auto border-b border-line px-1 [scrollbar-width:none]
          [&::-webkit-scrollbar]:hidden">
        {tabs.map((tab) => {
          const selected = tab.id === current;
          return (
            <button key={tab.id} type="button" role="tab" id={`${prefix}-${tab.id}`} aria-selected={selected}
              aria-controls={`${prefix}-panel`} tabIndex={selected ? 0 : -1} onClick={() => onChange(tab.id)}
              className={`-mb-px flex items-center gap-1.5 whitespace-nowrap border-b-2 px-3 py-2 font-medium
                transition-colors ${selected ? "border-teal text-ink" : "border-transparent text-ink-2 hover:text-ink"}`}>
              {tab.label}
              {tab.count ? (
                <span className={`rounded-full px-1.5 text-xs font-semibold ${selected
                  ? "bg-teal-soft text-teal" : "bg-surface-2 text-ink-2"}`}>{tab.count}</span>
              ) : null}
            </button>
          );
        })}
      </div>
      <div role="tabpanel" id={`${prefix}-panel`} aria-labelledby={`${prefix}-${current}`} className="min-w-0">
        {children}
      </div>
    </div>
  );
}
