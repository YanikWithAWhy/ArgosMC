/** What had the focus, newest last. */
let trail: HTMLElement[] = [];

/**
 * Remembers where the focus was. Base UI does so by itself, but too late for dialogs whose first field takes the focus
 * as it appears, and not across a menu that opens a dialog that opens another one.
 */
export function followFocus(): void {
  document.addEventListener("focusin", ({ target }) => {
    if (target instanceof HTMLElement && !target.hasAttribute("data-base-ui-focus-guard")) {
      trail = [...trail.filter((one) => one !== target && one.isConnected).slice(-60), target];
    }
  });
}

/** Where the focus goes when this dialog closes: to the last place outside of it that is still there. */
export const cameFrom = (dialog: HTMLElement | null): HTMLElement | true =>
  trail.findLast((one) => one.isConnected && !dialog?.contains(one) && !one.closest("[data-closed], [data-ending-style], [role='menu']")) ?? true;

/** After a form was sent with something missing, the cursor goes to the first field that is marked, in every form. */
export function followErrors(): void {
  document.addEventListener("submit", ({ target }) => {
    window.setTimeout(() => {
      if (target instanceof HTMLElement) {
        target.querySelector<HTMLElement>("[data-invalid] :is(input, textarea, button), [aria-invalid='true']")?.focus();
      }
    }, 60);
  }, true);
}
