import { Menu, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useLocation } from "react-router";
import { Button } from "../../ui/Button";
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
      <Button size="sm" onClick={() => setOpen(true)} aria-haspopup="dialog" icon={<Menu aria-hidden className="size-4" />}>
        Cases
      </Button>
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
              <Button variant="quiet" onClick={() => setOpen(false)} aria-label="Close the case list" className="px-2.5">
                <X aria-hidden className="size-5" />
              </Button>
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
