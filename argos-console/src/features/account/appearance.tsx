import { Check, MonitorCog } from "lucide-react";
import { ACCENTS, STANDARD, THEMES, useAppearance, wear } from "../../core/appearance";
import type { Appearance } from "../../core/contract";
import { change } from "../../core/http";
import { useAction } from "../../core/query";
import { Button } from "../../kit/button";
import { Panel } from "../../kit/data";
import { Toggle } from "../../kit/field";
import { AccountFrame } from "./account";

/** Every choice is worn at once and saved with the account, so it is there on every device. */
export function AppearancePage() {
  const look = useAppearance();
  const save = useAction((next: Appearance) => change("/account/appearance", next), { refresh: ["/account/appearance"] });
  const put = (part: Partial<Appearance>) => {
    const next = { ...look, ...part };
    wear(next);
    save.mutate(next);
  };
  const standard = (Object.keys(STANDARD) as (keyof Appearance)[]).every((key) => look[key] === STANDARD[key]);
  return (
    <AccountFrame title="Appearance" about="Saved with your account, for every device you sign in on.">
      <Panel title="Theme" actions={standard ? null : <Button small onClick={() => put(STANDARD)}>Back to standard</Button>}>
        <div className="themes" role="radiogroup" aria-label="Theme">
          <Swatch label="Same as system" checked={look.theme === "system"} onPick={() => put({ theme: "system" })} system />
          {THEMES.map(({ value, label, mode }) => (
            <Swatch key={value} label={label} theme={value} mode={mode} checked={look.theme === value} onPick={() => put({ theme: value })} />
          ))}
        </div>
      </Panel>
      <Panel title="Accent">
        <div className="accents" role="radiogroup" aria-label="Accent">
          {ACCENTS.map(({ value, label }) => (
            <label key={value} className="accent" data-on={look.accent === value || undefined}>
              <input type="radio" name="accent" className="sr-only" checked={look.accent === value} onChange={() => put({ accent: value })} />
              <span className="accent-dot" data-swatch={value} aria-hidden>{look.accent === value ? <Check size={14} strokeWidth={3} /> : null}</span>
              {label}
            </label>
          ))}
        </div>
      </Panel>
      <Panel title="Reading and moving">
        <div className="stack gap-5">
          <Toggle checked={look.highContrast} onChange={(highContrast) => put({ highContrast })} label="More contrast" hint="Brighter text and clearer lines." />
          <Toggle checked={look.compact} onChange={(compact) => put({ compact })} label="Compact" hint="Smaller rows, so more fits on the screen." />
          <Toggle checked={look.reduceMotion} onChange={(reduceMotion) => put({ reduceMotion })} label="Less motion" hint="Things appear at once instead of moving. Also on when your system asks for it." />
        </div>
      </Panel>
    </AccountFrame>
  );
}

function Swatch({ label, theme, mode, checked, onPick, system }: {
  label: string;
  theme?: string;
  mode?: "light" | "dark";
  checked: boolean;
  onPick: () => void;
  system?: boolean;
}) {
  return (
    <label className="swatch" data-on={checked || undefined}>
      <input type="radio" name="theme" className="sr-only" checked={checked} onChange={onPick} />
      {/* The picture wears the theme itself, so it can never show something else than what one gets. */}
      <span className="swatch-picture" data-picture={theme ?? "system"} data-picture-mode={mode} aria-hidden>
        {system ? <MonitorCog size={22} /> : <><span className="swatch-side" /><span className="swatch-panel"><span /><span /><span /></span></>}
      </span>
      <span className="row gap-1">{label}{checked ? <Check size={15} aria-hidden /> : null}</span>
    </label>
  );
}
