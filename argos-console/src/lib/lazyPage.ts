import { lazy, type ComponentType } from "react";

/*
 * Pages most staff rarely open load on demand, from files whose names change with every build. A tab still open from
 * before an update asks for the old names, which are gone, and the page would not load. Then the Console reloads once
 * to get the new set. Never twice within a minute, so a Core that is really down still shows its error.
 */

const KEY = "argos.reloadedForUpdate";
const ONCE_PER = 60_000;

/** Reloads the Console unless it just did; whether it reloads. */
export function reloadForUpdate(): boolean {
  try {
    const last = Number(sessionStorage.getItem(KEY) ?? 0);
    if (Date.now() - last < ONCE_PER) {
      return false;
    }
    sessionStorage.setItem(KEY, String(Date.now()));
  } catch {
    // Without storage it cannot tell whether it just reloaded; rather show the error than reload forever.
    return false;
  }
  window.location.reload();
  return true;
}

/** A page loaded on demand, which reloads the Console once when its file is gone after an update. */
// eslint-disable-next-line @typescript-eslint/no-explicit-any -- the type React.lazy itself takes
export function lazyPage<T extends ComponentType<any>>(load: () => Promise<{ default: T }>) {
  return lazy(() => load().catch((error: unknown) => {
    if (reloadForUpdate()) {
      // The page is going away; keep showing the loading state until it does.
      return new Promise<{ default: T }>(() => {});
    }
    throw error;
  }));
}
