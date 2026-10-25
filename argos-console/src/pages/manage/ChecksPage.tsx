import { useQuery } from "@tanstack/react-query";
import { get } from "../../api/client";
import type { CheckStats, CheckVerdict } from "../../api/types";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading, SilentTag, When } from "../../ui/bits";

const VERDICTS: Record<CheckVerdict, { label: string; style: string }> = {
  COLLECTING: { label: "Too few verdicts", style: "text-ink-2" },
  READY: { label: "Ready to leave silent mode", style: "font-medium text-good" },
  GOOD: { label: "Few false alarms", style: "text-good" },
  TOO_MANY_FALSE_ALARMS: { label: "Too many false alarms", style: "font-medium text-danger" },
};

const percent = (rate: number) => `${Math.round(rate * 1000) / 10} %`;

/**
 * How each anticheat check does. A case found unjustified after a check flagged the player counts as a false alarm
 * of that check. Own checks start in silent mode and should only leave it when this page says they are ready.
 */
export default function ChecksPage() {
  const { can } = useSession();
  const checks = useQuery({ queryKey: ["checks"], queryFn: () => get<CheckStats[]>("/checks"), enabled: can("cases.view") });

  if (!can("cases.view")) {
    return <p className="text-ink-2">Your role does not see cases, so it does not see how checks do either.</p>;
  }
  const rules = checks.data?.[0];
  return (
    <div className="flex flex-col gap-8">
      <div className="flex max-w-[68ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Anticheat checks</h2>
        <p className="text-ink-2">
          Flags of the last 30 days, and the verdicts of the last 180 days on players each check flagged. A case found
          unjustified counts as a false alarm of every check that flagged the player in the week before it opened.
        </p>
        <p className="text-ink-2">
          Own checks of Argos start <SilentTag />: their flags are shown, but count for nothing. Switch a check on
          in the game server’s <code>checks.yml</code> once it is ready
          {rules ? <>: at least {rules.minDecided} decided cases and at most {percent(rules.maxFalseAlarmRate)} false
            alarms</> : null}.
        </p>
      </div>
      {checks.isPending ? <Loading /> : checks.isError ? <ErrorNote error={checks.error} /> : checks.data.length === 0 ? (
        <Empty title="No flags yet">Checks appear here once they flag a player.</Empty>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <caption className="sr-only">Flags and false alarms per check</caption>
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">Check</th>
                <th scope="col" className="py-2 pr-4 text-right font-medium">Flags</th>
                <th scope="col" className="py-2 pr-4 text-right font-medium">Players</th>
                <th scope="col" className="py-2 pr-4 text-right font-medium">Justified</th>
                <th scope="col" className="py-2 pr-4 text-right font-medium">Unjustified</th>
                <th scope="col" className="py-2 pr-4 text-right font-medium">False alarms</th>
                <th scope="col" className="py-2 font-medium">Verdict</th>
              </tr>
            </thead>
            <tbody>
              {checks.data.map((check) => (
                <tr key={`${check.source}:${check.check}`} className="border-b border-line align-top">
                  <td className="py-2.5 pr-4">
                    <span className="font-medium">{check.check}</span>
                    <span className="ml-2 text-[0.8125rem] text-ink-3">{check.source}</span>
                    {check.silent ? <span className="ml-2"><SilentTag /></span> : null}
                    {check.lastAt ? (
                      <span className="block text-[0.8125rem] text-ink-3">Last flag <When at={check.lastAt} /></span>
                    ) : null}
                  </td>
                  <td className="py-2.5 pr-4 text-right">{check.flags}</td>
                  <td className="py-2.5 pr-4 text-right">{check.players}</td>
                  <td className="py-2.5 pr-4 text-right">{check.justified}</td>
                  <td className="py-2.5 pr-4 text-right">
                    {check.unjustified}
                    {check.unclear > 0 ? <span className="block text-[0.8125rem] text-ink-3">{check.unclear} unclear</span> : null}
                  </td>
                  <td className="py-2.5 pr-4 text-right">{check.falseAlarmRate === null ? "–" : percent(check.falseAlarmRate)}</td>
                  <td className={`py-2.5 text-[0.875rem] ${VERDICTS[check.verdict].style}`}>{VERDICTS[check.verdict].label}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
