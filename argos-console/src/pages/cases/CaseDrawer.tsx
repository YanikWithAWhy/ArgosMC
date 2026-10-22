import { Menu, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useLocation } from "react-router";
import { CaseList, DEFAULT_FILTER, type CaseFilter } from "./CaseList";

/** The case list behind a menu button, so an open case gets the whole screen. */
export function CaseDrawer() {
  const [open, setOpen] = useState(false);
  const [filter, setFilter] = useState<CaseFilter>(DEFAULT_FILTER);
  const ref = useRef<HTMLDialogElement>(null);
  const location = useLocation();

  useEffect(() => {
    setOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    const dialog = ref.current;
    if (open && dialog && !dialog.open) {
      dialog.showModal();
    } else if (!open && dialog?.open) {
      dialog.close();
    }
  }, [open]);

  return (
    <>
      <button type="button" onClick={() => setOpen(true)} aria-haspopup="dialog"
        className="inline-flex min-h-9 items-center gap-2 rounded-md border border-line-strong bg-surface px-3 font-medium
          hover:bg-surface-2">
        <Menu aria-hidden className="size-4" /> Cases
      </button>
      <dialog ref={ref} className="drawer" aria-label="Cases" onClose={() => setOpen(false)}
        onClick={(event) => {
          // A click on the backdrop lands on the dialog element itself.
          if (event.target === ref.current) {
            setOpen(false);
          }
        }}>
        {open ? (
          <div className="flex h-full flex-col gap-3 p-4">
            <div className="flex items-center justify-between">
              <h2>Cases</h2>
              <button type="button" onClick={() => setOpen(false)} aria-label="Close the case list"
                className="grid size-9 place-items-center rounded-md text-ink-2 hover:bg-surface-2 hover:text-ink">
                <X aria-hidden className="size-5" />
              </button>
            </div>
            <div className="min-h-0 flex-1 overflow-y-auto">
              <CaseList filter={filter} onChange={setFilter} idPrefix="drawer" />
            </div>
          </div>
        ) : null}
      </dialog>
    </>
  );
}
