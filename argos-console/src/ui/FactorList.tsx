import type { Factor } from "../api/types";

/** What each part of the score stands for, in words a new member of staff understands. */
const NAMES: Record<string, string> = {
  flags: "Anticheat flags",
  new_account: "New account",
  reports: "Reports by players",
  prior_punishments: "Punished before",
  banned_alt: "Linked to a banned account",
  vpn: "Hides their location (VPN)",
  clean_history: "Long clean record",
  security_ban: "Locked by a security ban",
  online_flagged: "Flagged while still online",
  aging: "Waiting in the queue",
};

/**
 * Every point of a score with its reason. Bars show the share of the 100 points a score can reach; points that
 * lower the risk are drawn from the other side.
 */
export function FactorList({ factors }: { factors: Factor[] }) {
  if (factors.length === 0) {
    return <p className="text-ink-2">Nothing raises the score yet.</p>;
  }
  return (
    // Laid out by the space it gets, not the window: the list sits in wide main columns and narrow side panels.
    <ul className="@container m-0 flex list-none flex-col gap-3 p-0">
      {factors.map((factor) => (
        <li key={factor.key} className="grid grid-cols-[minmax(0,1fr)_3.5rem] items-center gap-x-4 gap-y-1
          @lg:grid-cols-[13rem_minmax(0,1fr)_3.5rem]">
          <span className="flex flex-col">
            <span className="font-medium">{NAMES[factor.key] ?? factor.key}</span>
            <span className="text-[0.8125rem] text-ink-3">
              {factor.points < 0 ? "lowers the risk" : factor.urgency ? "makes it more urgent" : "raises the risk"}
            </span>
          </span>
          <span className="col-span-2 row-start-2 text-[0.8125rem] text-ink-2 @lg:col-span-1 @lg:col-start-2 @lg:row-start-1">
            {factor.detail}
            <span aria-hidden className="mt-1 block h-1.5 overflow-hidden rounded-full bg-surface-2">
              <span className={`block h-full rounded-full ${factor.points < 0 ? "ml-auto bg-good" : factor.urgency
                ? "bg-p2" : "bg-teal"}`} style={{ width: `${Math.min(100, Math.abs(factor.points))}%` }} />
            </span>
          </span>
          <span className={`text-right font-semibold ${factor.points < 0 ? "text-good" : ""}`}>
            {factor.points > 0 ? `+${factor.points}` : factor.points}
          </span>
        </li>
      ))}
    </ul>
  );
}
