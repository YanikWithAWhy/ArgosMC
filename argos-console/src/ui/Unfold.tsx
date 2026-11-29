import type { ReactNode } from "react";

/**
 * Content that unfolds when it opens and folds away when it closes, instead of jumping in. Closed, it stays in the
 * page but cannot be reached with the keyboard or a screen reader.
 */
export function Unfold({ open, children, className = "" }: { open: boolean; children: ReactNode; className?: string }) {
  return (
    <div className={`unfold ${open ? "unfold-open" : ""} ${className}`} inert={!open} aria-hidden={open ? undefined : true}>
      <div>{children}</div>
    </div>
  );
}
