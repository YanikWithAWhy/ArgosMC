import { Check, Search, Send, X } from "lucide-react";
import type { AppealStatus } from "../api/types";
import { formatDateTime } from "../lib/format";

/**
 * Where an appeal stands, as three steps: sent, with the staff, decided. The last step shows the outcome; the step
 * the appeal waits at is marked as the current one. Before it is sent, sending is that step.
 *
 * @param status {@code null} while the appeal is not sent yet
 */
export function AppealProgress({ status, createdAt = null, decidedAt = null }: {
  status: AppealStatus | null;
  createdAt?: string | null;
  decidedAt?: string | null;
}) {
  const sent = status !== null;
  const decided = sent && status !== "OPEN";
  const steps = [
    { label: sent ? "Sent" : "Send", detail: sent && createdAt ? formatDateTime(createdAt) : "Tell the staff why",
      icon: Send, state: sent ? "done" as const : "current" as const },
    { label: decided ? "Reviewed" : "With the staff", detail: decided ? "" : sent ? "Waiting for an answer" : "",
      icon: Search, state: decided ? "done" as const : sent ? "current" as const : "todo" as const },
    {
      label: status === "ACCEPTED" ? "Accepted" : status === "REJECTED" ? "Turned down" : "Decided",
      detail: decidedAt ? formatDateTime(decidedAt) : "",
      icon: status === "REJECTED" ? X : Check,
      state: status === "ACCEPTED" ? "accepted" as const : status === "REJECTED" ? "rejected" as const : "todo" as const,
    },
  ];
  const tone = {
    done: "border-teal bg-teal text-on-teal",
    current: "border-teal bg-surface text-teal ring-4 ring-teal/20 motion-safe:animate-pulse",
    accepted: "border-good bg-good text-white",
    rejected: "border-danger bg-danger text-white",
    todo: "border-line-strong bg-surface text-ink-3",
  };
  return (
    <ol className="m-0 grid list-none grid-cols-3 p-0" aria-label="Where the appeal stands">
      {steps.map((step, index) => {
        const Icon = step.icon;
        const reached = step.state !== "todo";
        const nextReached = index < steps.length - 1 && steps[index + 1]!.state !== "todo";
        return (
          <li key={index} className="relative flex flex-col items-center gap-1.5 text-center"
            aria-current={step.state === "current" ? "step" : undefined}>
            {index < steps.length - 1 ? (
              <span aria-hidden className={`absolute left-1/2 top-[1.125rem] h-0.5 w-full
                ${nextReached ? "bg-teal" : "bg-line-strong"}`} />
            ) : null}
            <span className={`relative z-10 flex size-9 items-center justify-center rounded-full border-2
              transition-colors ${tone[step.state]}`}>
              <Icon aria-hidden className="size-4" />
            </span>
            <span className={`text-[0.875rem] font-semibold ${reached ? "text-ink" : "text-ink-3"}`}>{step.label}</span>
            {step.detail ? <span className="text-xs text-ink-3">{step.detail}</span> : null}
          </li>
        );
      })}
    </ol>
  );
}
