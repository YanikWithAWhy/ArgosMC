import { useSyncExternalStore } from "react";
import type { Appearance } from "./contract";

export const STANDARD: Appearance = { theme: "system", accent: "peacock", highContrast: false, compact: false, reduceMotion: false };

/** `base` and `hue` only draw the small pictures in the settings; the themes themselves are in style/tokens.css. */
export const THEMES: { value: string; label: string; mode: "light" | "dark" }[] = [
  { value: "dark", label: "Deepslate", mode: "dark" },
  { value: "darker", label: "Darker", mode: "dark" },
  { value: "oceanic", label: "Oceanic", mode: "dark" },
  { value: "palenight", label: "Palenight", mode: "dark" },
  { value: "deep-ocean", label: "Deep ocean", mode: "dark" },
  { value: "light", label: "Daylight", mode: "light" },
  { value: "lighter", label: "Lighter", mode: "light" },
  { value: "solarized", label: "Solarized", mode: "light" },
];

/** The Core calls the standard accent "peacock"; here it is the one without a hue. */
export const ACCENTS: { value: string; label: string }[] = [
  { value: "peacock", label: "Standard" },
  { value: "blue", label: "Blue" },
  { value: "indigo", label: "Indigo" },
  { value: "violet", label: "Violet" },
  { value: "plum", label: "Plum" },
  { value: "moss", label: "Moss" },
  { value: "graphite", label: "Graphite" },
];

// The last appearance is kept in this browser so the login page already looks right. It is a preference, not a secret.
const KEPT = "argos.appearance.v2";
const osDark = window.matchMedia("(prefers-color-scheme: dark)");
const listeners = new Set<() => void>();
let current: Appearance = remembered();

function remembered(): Appearance {
  try {
    const kept = JSON.parse(localStorage.getItem(KEPT) ?? "null") as Partial<Appearance> | null;
    return { ...STANDARD, ...kept };
  } catch {
    return STANDARD;
  }
}

function paint(): void {
  const root = document.documentElement.dataset;
  const theme = current.theme === "system" ? (osDark.matches ? "dark" : "light") : current.theme;
  root.theme = theme;
  root.mode = THEMES.find((one) => one.value === theme)?.mode ?? "dark";
  root.accent = current.accent;
  root.contrast = current.highContrast ? "more" : "normal";
  root.density = current.compact ? "compact" : "normal";
  root.motion = current.reduceMotion ? "reduce" : "normal";
  // The browser's own frame on a phone takes the colour of the page.
  const ground = getComputedStyle(document.documentElement).getPropertyValue("--ground");
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", ground);
}

/** Shows an appearance at once; saving it for the account is up to the settings page. */
export function wear(next: Appearance): void {
  current = next;
  try {
    localStorage.setItem(KEPT, JSON.stringify(next));
  } catch {
    // A browser without storage simply starts with the standard look.
  }
  paint();
  listeners.forEach((listener) => listener());
}

export function startAppearance(): void {
  paint();
  osDark.addEventListener("change", paint);
}

const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
};

export const useAppearance = () => useSyncExternalStore(subscribe, () => current);
