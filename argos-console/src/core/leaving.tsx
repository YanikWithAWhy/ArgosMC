import { useEffect, useRef } from "react";
import { useBlocker } from "react-router";
import { useAsk } from "../kit/ask";

interface Words {
  title: string;
  body: string;
  action: string;
}
const PAGE: Words = { title: "Leave without saving?", body: "Your changes on this page are lost.", action: "Leave page" };

/**
 * Asks before a page with unsaved changes is left, inside the Console and when the tab is closed. `words` has to be the
 * same object every time.
 */
export function useLeaving(changed: boolean, words: Words = PAGE): { allow: () => void } {
  const allowed = useRef(false);
  const ask = useAsk();
  const blocker = useBlocker(({ currentLocation, nextLocation }) =>
    changed && !allowed.current && currentLocation.pathname !== nextLocation.pathname);
  useEffect(() => {
    if (blocker.state !== "blocked") {
      return;
    }
    ask({ ...words, danger: true }).then(() => blocker.proceed(), () => blocker.reset());
  }, [blocker, ask, words]);
  useEffect(() => {
    if (!changed) {
      return;
    }
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [changed]);
  // Called right before leaving after a save, when the page still holds the old state.
  return { allow: () => { allowed.current = true; } };
}
