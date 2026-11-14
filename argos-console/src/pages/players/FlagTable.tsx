import type { CheckSummary } from "../../api/types";
import { Chip } from "../../ui/Chip";
import { When } from "../../ui/bits";

/** What the severity column means, on hover over its heading. */
const SEVERITY_HINT = "The anticheat scores each kind of cheat on its own scale: the higher, the more suspicious. "
  + "Compare it only within the same kind of cheat.";

/** The anticheat that flagged, e.g. "grim" → "Grim". */
const sourceName = (source: string) => source.charAt(0).toUpperCase() + source.slice(1);

/** Flags per kind of cheat, the ones flagged most on top. */
export function FlagTable({ checks }: { checks: CheckSummary[] }) {
  return (
    <div className="overflow-x-auto">
      <table className="dense w-full border-collapse text-left">
        <caption className="sr-only">Anticheat flags by suspected cheat</caption>
        <thead>
          <tr className="border-b border-line text-[0.8125rem] text-ink-3">
            <th scope="col" className="py-1.5 pr-4 font-medium">Suspected cheat</th>
            <th scope="col" className="py-1.5 pr-4 text-right font-medium">Times flagged</th>
            <th scope="col" className="py-1.5 pr-4 text-right font-medium" title={SEVERITY_HINT}>Highest severity</th>
            <th scope="col" className="py-1.5 font-medium">Last time</th>
          </tr>
        </thead>
        <tbody>
          {checks.map((check) => (
            <tr key={`${check.source}:${check.check}`} className="border-b border-line last:border-0">
              <td className="py-2 pr-4">
                <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
                  <span className="font-medium">{check.check}</span>
                  <span className="text-[0.8125rem] text-ink-3" title="The anticheat that noticed it">
                    {sourceName(check.source)}
                  </span>
                  {check.silent ? (
                    <Chip title="This check is still on trial (silent mode): its flags are shown, but do not count yet.">
                      Not counted
                    </Chip>
                  ) : null}
                </span>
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
