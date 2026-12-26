import { Toast } from "@base-ui/react/toast";
import { CircleAlert, CircleCheck, X } from "lucide-react";
import type { ReactNode } from "react";
import { explain } from "../core/http";

const manager = Toast.createToastManager();

/** Short messages about what just happened. Failures stay longer and are read out at once. */
export const notify = {
  done: (text: string) => {
    manager.add({ title: text, type: "done", timeout: 4000 });
  },
  failed: (error: unknown) => {
    manager.add({ title: explain(error), type: "failed", timeout: 9000, priority: "high" });
  },
};

export function Toasts({ children }: { children: ReactNode }) {
  return (
    <Toast.Provider toastManager={manager} limit={3}>
      {children}
      <Toast.Portal>
        <Toast.Viewport className="toasts">
          <Stack />
        </Toast.Viewport>
      </Toast.Portal>
    </Toast.Provider>
  );
}

function Stack() {
  const { toasts } = Toast.useToastManager();
  return toasts.map((toast) => (
    <Toast.Root key={toast.id} toast={toast} className="toast" swipeDirection={["right", "down"]}>
      <Toast.Content className="toast-content">
        {toast.type === "failed"
          ? <CircleAlert size={18} className="tone-critical" aria-hidden />
          : <CircleCheck size={18} className="tone-good" aria-hidden />}
        <Toast.Title className="toast-text" render={<p />} />
        <Toast.Close className="icon-btn" aria-label="Dismiss"><X size={16} aria-hidden /></Toast.Close>
      </Toast.Content>
    </Toast.Root>
  ));
}
