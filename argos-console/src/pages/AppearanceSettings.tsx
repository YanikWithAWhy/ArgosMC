import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Check } from "lucide-react";
import { useEffect, type CSSProperties, type MouseEvent, type ReactNode } from "react";
import { useLocation } from "react-router";
import {
  ACCENTS, saveAppearance, THEMES, type Accent, type Appearance, type ThemeChoice,
} from "../lib/theme";
import { APPEARANCE_KEY, useAppearance } from "../lib/useAppearance";
import { ErrorNote, Loading, Section } from "../ui/bits";

type Origin = { x: number; y: number };

/**
 * Themes, accent colour and a few options, after the settings of Material Theme UI: each theme is a small
 * picture of the Console in its colours, so the choice is made by looking, not by reading names.
 */
export function AppearanceSettings() {
  const appearance = useAppearance();
  const client = useQueryClient();
  const save = useMutation({
    // Merged into the newest choice, so two quick clicks do not undo each other.
    mutationFn: ({ change, origin }: { change: Partial<Appearance>; origin?: Origin }) => {
      const next = { ...client.getQueryData<Appearance>(APPEARANCE_KEY)!, ...change };
      client.setQueryData(APPEARANCE_KEY, next);
      return saveAppearance(next, origin);
    },
    onError: () => client.invalidateQueries({ queryKey: APPEARANCE_KEY }),
  });
  const current = appearance.data;
  const hash = useLocation().hash;
  // The account menu links here directly.
  useEffect(() => {
    if (hash === "#appearance" && current) {
      document.getElementById("appearance")?.scrollIntoView({ block: "start" });
    }
  }, [hash, current !== undefined]);
  const change = (value: Partial<Appearance>, event?: MouseEvent) =>
    save.mutate({ change: value, origin: event && event.clientX > 0 ? { x: event.clientX, y: event.clientY } : undefined });

  return (
    <Section title="Appearance" id="appearance">
      <p className="text-ink-2">Applies at once and follows you to every browser you log in with.</p>
      {!current ? <Loading /> : (
        <div className="flex flex-col gap-7">
          <fieldset className="m-0 flex flex-col border-0 p-0">
            <legend className="mb-3 font-medium">Theme</legend>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
              <ThemeCard value="system" label="Like the system" hint="light or dark" current={current} onPick={change}>
                <div className="relative h-full">
                  <MiniConsole palette="light" mode="light" accent={current.accent} />
                  <div className="absolute inset-0 [clip-path:polygon(100%_0,100%_100%,0_100%)]">
                    <MiniConsole palette="dark" mode="dark" accent={current.accent} />
                  </div>
                </div>
              </ThemeCard>
              {THEMES.map((theme) => (
                <ThemeCard key={theme.value} value={theme.value} label={theme.label} hint={theme.mode}
                  current={current} onPick={change}>
                  <MiniConsole palette={theme.value} mode={theme.mode} accent={current.accent} />
                </ThemeCard>
              ))}
            </div>
          </fieldset>

          <fieldset className="m-0 flex flex-col border-0 p-0">
            <legend className="mb-3 font-medium">Accent colour</legend>
            <div className="flex flex-wrap gap-x-4 gap-y-3">
              {ACCENTS.map((accent) => (
                <AccentSwatch key={accent.value} accent={accent.value} label={accent.label} light={accent.light}
                  dark={accent.dark} chosen={current.accent === accent.value}
                  onPick={(event) => change({ accent: accent.value }, event)} />
              ))}
            </div>
            <p className="mt-3 text-[0.8125rem] text-ink-3">
              Buttons, links and focus rings take it. Priorities, punishments and warnings keep their own colours, so
              they mean the same for the whole team.
            </p>
          </fieldset>

          <fieldset className="m-0 flex flex-col gap-1 border-0 p-0">
            <legend className="mb-2 font-medium">Options</legend>
            <Toggle label="High contrast" hint="Stronger text and lines on any theme."
              on={current.highContrast} onChange={(on) => change({ highContrast: on })} />
            <Toggle label="Compact" hint="Less room between things, so more fits on the screen."
              on={current.compact} onChange={(on) => change({ compact: on })} />
            <Toggle label="Reduce animations" hint="No animations, also where your system allows them."
              on={current.reduceMotion} onChange={(on) => change({ reduceMotion: on })} />
          </fieldset>
          {save.isError ? <ErrorNote error={save.error} /> : null}
        </div>
      )}
    </Section>
  );
}

function ThemeCard({ value, label, hint, current, onPick, children }: {
  value: ThemeChoice;
  label: string;
  hint: string;
  current: Appearance;
  onPick: (change: Partial<Appearance>, event?: MouseEvent) => void;
  children: ReactNode;
}) {
  const chosen = current.theme === value;
  return (
    <label className={`theme-card group ${chosen ? "theme-card-chosen" : ""}`}
      onClick={(event) => {
        if (!chosen) {
          event.preventDefault();
          onPick({ theme: value }, event);
        }
      }}>
      <input type="radio" name="theme" value={value} checked={chosen} className="sr-only"
        onChange={() => onPick({ theme: value })} />
      <span aria-hidden className="block aspect-[16/10] overflow-hidden rounded-md border border-line">
        {children}
      </span>
      <span className="flex items-center justify-between gap-2 px-0.5">
        <span className="flex flex-col leading-tight">
          <span className="font-medium">{label}</span>
          <span className="text-xs text-ink-3">{hint}</span>
        </span>
        {chosen ? (
          <span className="pop grid size-5 shrink-0 place-items-center rounded-full bg-teal text-on-teal">
            <Check aria-hidden className="size-3.5" strokeWidth={3} />
          </span>
        ) : null}
      </span>
    </label>
  );
}

/**
 * A tiny Console in one theme's colours: the theme's tokens apply to this element alone, so it shows the real
 * palette, not an imitation of it.
 */
function MiniConsole({ palette, mode, accent }: { palette: string; mode: "light" | "dark"; accent: Accent }) {
  return (
    <span data-theme={palette} data-mode={mode} data-accent={accent} className="flex h-full flex-col bg-bg">
      <span className="flex h-[18%] items-center gap-1 border-b border-line bg-surface px-[6%]">
        <span className="size-1.5 rounded-full bg-bronze" />
        <span className="h-1 w-[18%] rounded-full bg-ink-2" />
        <span className="h-1 w-[12%] rounded-full bg-teal" />
        <span className="ml-auto h-1.5 w-[22%] rounded-full border border-line-strong" />
      </span>
      <span className="flex flex-1 gap-[5%] p-[6%]">
        <span className="flex flex-1 flex-col gap-1 rounded bg-surface p-[6%]">
          <span className="h-1 w-3/4 rounded-full bg-ink" />
          <span className="h-1 w-1/2 rounded-full bg-ink-3" />
          <span className="mt-auto flex gap-1">
            <span className="h-2 w-[30%] rounded-sm bg-p1-soft" />
            <span className="h-2 w-[38%] rounded-sm bg-teal" />
          </span>
        </span>
        <span className="flex w-[34%] flex-col gap-1 rounded bg-surface-2 p-[6%]">
          <span className="h-1 w-full rounded-full bg-ink-2" />
          <span className="h-1 w-2/3 rounded-full bg-ink-3" />
          <span className="h-1 w-4/5 rounded-full bg-ink-3" />
        </span>
      </span>
    </span>
  );
}

function AccentSwatch({ accent, label, light, dark, chosen, onPick }: {
  accent: Accent;
  label: string;
  light: string;
  dark: string;
  chosen: boolean;
  onPick: (event?: MouseEvent) => void;
}) {
  return (
    <label className="flex w-16 cursor-pointer flex-col items-center gap-1.5 text-[0.8125rem]"
      onClick={(event) => {
        if (!chosen) {
          event.preventDefault();
          onPick(event);
        }
      }}>
      <input type="radio" name="accent" value={accent} checked={chosen} className="peer sr-only"
        onChange={() => onPick()} />
      <span aria-hidden style={{ "--swatch-light": light, "--swatch-dark": dark } as CSSProperties}
        className={`swatch peer-focus-visible:outline-2 peer-focus-visible:outline-offset-4
          peer-focus-visible:outline-[var(--focus)] grid size-9 place-items-center rounded-full bg-[var(--swatch-light)]
          dark:bg-[var(--swatch-dark)] ${chosen ? "swatch-chosen" : ""}`}>
        {chosen ? <Check className="pop size-4 text-surface" strokeWidth={3} /> : null}
      </span>
      <span className={chosen ? "font-medium text-ink" : "text-ink-2"}>{label}</span>
    </label>
  );
}

function Toggle({ label, hint, on, onChange }: {
  label: string;
  hint: string;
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
