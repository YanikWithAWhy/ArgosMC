import type { CheckSummary } from "../../api/types";
import { SilentTag, When } from "../../ui/bits";

/** Flags per check, the checks that flagged most on top. */
export function FlagTable({ checks }: { checks: CheckSummary[] }) {
  return (
    <div className="overflow-x-auto">
      <table className="dense w-full border-collapse text-left">
        <caption className="sr-only">Anticheat flags per check</caption>
        <thead>
          <tr className="border-b border-line text-[0.8125rem] text-ink-3">
            <th scope="col" className="py-1.5 pr-4 font-medium">Check</th>
            <th scope="col" className="py-1.5 pr-4 text-right font-medium">Flags</th>
            <th scope="col" className="py-1.5 pr-4 text-right font-medium">Highest level</th>
            <th scope="col" className="py-1.5 font-medium">Last</th>
          </tr>
        </thead>
        <tbody>
          {checks.map((check) => (
            <tr key={`${check.source}:${check.check}`} className="border-b border-line last:border-0">
              <td className="py-2 pr-4">
                <span className="font-medium">{check.check}</span>
                <span className="ml-2 text-[0.8125rem] text-ink-3">{check.source}</span>
                {check.silent ? <span className="ml-2"><SilentTag /></span> : null}
              </td>
              <td className="py-2 pr-4 text-right">{check.flags}</td>
              <td className="py-2 pr-4 text-right">{Math.round(check.maxViolations * 10) / 10}</td>
              <td className="py-2 text-ink-2"><When at={check.lastAt} /></td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
