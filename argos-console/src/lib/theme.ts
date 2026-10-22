export type ThemeChoice = "system" | "light" | "dark";

const KEY = "argos.theme";
const media = () => window.matchMedia("(prefers-color-scheme: dark)");

export function storedTheme(): ThemeChoice {
  try {
    const value = window.localStorage.getItem(KEY);
    return value === "light" || value === "dark" ? value : "system";
  } catch {
    return "system";
  }
}

export function applyTheme(choice: ThemeChoice) {
  const dark = choice === "dark" || (choice === "system" && media().matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
}

export function saveTheme(choice: ThemeChoice) {
  try {
    if (choice === "system") {
      window.localStorage.removeItem(KEY);
    } else {
      window.localStorage.setItem(KEY, choice);
    }
  } catch {
    // Private windows may refuse storage; the choice then lasts until reload.
  }
  applyTheme(choice);
}

/** Follows the system setting while the user has not picked a theme. */
export function watchSystemTheme() {
  media().addEventListener("change", () => applyTheme(storedTheme()));
}
