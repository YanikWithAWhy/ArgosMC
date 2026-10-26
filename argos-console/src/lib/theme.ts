import { put } from "../api/client";

export type ThemeChoice = "system" | "light" | "dark" | "lighter" | "solarized" | "oceanic" | "palenight"
  | "deep-ocean" | "darker";
export type Accent = "peacock" | "blue" | "indigo" | "violet" | "plum" | "moss" | "graphite";

/** How a staff member likes the Console: stored with their account, and in the browser for the first paint. */
export interface Appearance {
  theme: ThemeChoice;
  accent: Accent;
  highContrast: boolean;
  compact: boolean;
  reduceMotion: boolean;
}

/** In the order the account page offers them: Argos' own first, then the palettes after Material Theme UI. */
export const THEMES: { value: Exclude<ThemeChoice, "system">; label: string; mode: "light" | "dark" }[] = [
  { value: "light", label: "Argos Light", mode: "light" },
  { value: "dark", label: "Argos Dark", mode: "dark" },
  { value: "lighter", label: "Lighter", mode: "light" },
  { value: "solarized", label: "Solarized", mode: "light" },
  { value: "oceanic", label: "Oceanic", mode: "dark" },
  { value: "palenight", label: "Palenight", mode: "dark" },
  { value: "deep-ocean", label: "Deep Ocean", mode: "dark" },
  { value: "darker", label: "Darker", mode: "dark" },
];

/** In the order the account page offers them; peacock is Argos' own colour. */
export const ACCENTS: { value: Accent; label: string; light: string; dark: string }[] = [
  { value: "peacock", label: "Peacock", light: "#0a6b6b", dark: "#4cb5ac" },
  { value: "blue", label: "Blue", light: "#1f5fae", dark: "#6ea8ec" },
  { value: "indigo", label: "Indigo", light: "#4446b8", dark: "#9497f0" },
  { value: "violet", label: "Violet", light: "#7036a8", dark: "#bb8fe6" },
  { value: "plum", label: "Plum", light: "#a2316f", dark: "#ea86bd" },
  { value: "moss", label: "Moss", light: "#3f6a1f", dark: "#93c46a" },
  { value: "graphite", label: "Graphite", light: "#3d4b52", dark: "#b4c2c8" },
];

export const DEFAULT_APPEARANCE: Appearance = {
  theme: "system", accent: "peacock", highContrast: false, compact: false, reduceMotion: false,
};
const KEY = "argos.appearance";
const media = () => window.matchMedia("(prefers-color-scheme: dark)");
const motionMedia = () => window.matchMedia("(prefers-reduced-motion: reduce)");

let current: Appearance = DEFAULT_APPEARANCE;

/** What this browser used last; the account's choice replaces it once it has loaded. */
export function storedAppearance(): Appearance {
  try {
    // Before accents, only the theme was kept, under its own key.
    const value = (JSON.parse(window.localStorage.getItem(KEY) ?? "null")
      ?? { theme: window.localStorage.getItem("argos.theme") }) as Partial<Appearance> | null;
    return {
      theme: THEMES.some((theme) => theme.value === value?.theme) ? value!.theme! : "system",
      accent: ACCENTS.some((accent) => accent.value === value?.accent) ? value!.accent! : "peacock",
      highContrast: value?.highContrast === true,
      compact: value?.compact === true,
      reduceMotion: value?.reduceMotion === true,
    };
  } catch {
    return DEFAULT_APPEARANCE;
  }
}

export function currentAppearance(): Appearance {
  return current;
}

/** Light or dark, after the system setting for "system". */
export function modeOf(theme: ThemeChoice): "light" | "dark" {
  if (theme === "system") {
    return media().matches ? "dark" : "light";
  }
  return THEMES.find((option) => option.value === theme)?.mode ?? "light";
}

/** The palette a theme uses; "system" picks Argos' own light or dark one. */
export function paletteOf(theme: ThemeChoice): Exclude<ThemeChoice, "system"> {
  return theme === "system" ? modeOf(theme) : theme;
}

export function motionReduced(appearance: Appearance = current): boolean {
  return appearance.reduceMotion || motionMedia().matches;
}

function setAttributes(appearance: Appearance) {
  const root = document.documentElement.dataset;
  root.mode = modeOf(appearance.theme);
  root.theme = paletteOf(appearance.theme);
  root.accent = appearance.accent;
  root.contrast = appearance.highContrast ? "high" : "normal";
  root.density = appearance.compact ? "compact" : "normal";
  root.motion = appearance.reduceMotion ? "reduced" : "full";
}

/**
 * Applies an appearance. With an origin, the new look spreads from there in a circle, the way Material Theme UI
 * switches themes; without one, or with reduced motion, it changes at once.
 */
export function applyAppearance(appearance: Appearance, origin?: { x: number; y: number }) {
  const changed = paletteOf(appearance.theme) !== paletteOf(current.theme) || appearance.accent !== current.accent
    || appearance.highContrast !== current.highContrast;
  current = appearance;
  try {
    window.localStorage.setItem(KEY, JSON.stringify(appearance));
  } catch {
    // Private windows may refuse storage; the account still keeps the choice.
  }
  if (!origin || !changed || motionReduced(appearance) || !document.startViewTransition) {
    setAttributes(appearance);
    return;
  }
  const radius = Math.hypot(Math.max(origin.x, window.innerWidth - origin.x),
    Math.max(origin.y, window.innerHeight - origin.y));
  const transition = document.startViewTransition(() => setAttributes(appearance));
  void transition.ready.then(() => {
    document.documentElement.animate(
      { clipPath: [`circle(0px at ${origin.x}px ${origin.y}px)`, `circle(${radius}px at ${origin.x}px ${origin.y}px)`] },
      { duration: 520, easing: "cubic-bezier(0.2, 0, 0, 1)", pseudoElement: "::view-transition-new(root)" },
    );
  }).catch(() => undefined);
}

/** Applies at once and keeps it with the account, so it follows the user to every browser. */
export async function saveAppearance(appearance: Appearance, origin?: { x: number; y: number }) {
  applyAppearance(appearance, origin);
  await put<Appearance>("/account/appearance", appearance);
}

/** Follows the system setting while the user has not picked a theme. */
export function watchSystemTheme() {
  media().addEventListener("change", () => applyAppearance(current));
}
