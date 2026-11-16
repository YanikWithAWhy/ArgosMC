import { useEffect, type RefObject } from "react";

/**
 * Keeps a CSS variable on the page at the height of an element, so things can stick right below it: the case bar
 * below the top bar, whose height changes when its menu wraps onto a second line.
 */
export function useHeightVar(ref: RefObject<HTMLElement | null>, name: string) {
  useEffect(() => {
    const element = ref.current;
    if (!element) {
      return;
    }
    const root = document.documentElement;
    const observer = new ResizeObserver(() => {
      root.style.setProperty(name, `${element.getBoundingClientRect().height}px`);
    });
    observer.observe(element);
    return () => {
      observer.disconnect();
      root.style.removeProperty(name);
    };
  }, [ref, name]);
}
