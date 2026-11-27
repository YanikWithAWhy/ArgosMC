import { useMutation, useQuery } from "@tanstack/react-query";
import { ChevronDown } from "lucide-react";
import { Fragment, useState } from "react";
import { Link, useNavigate } from "react-router";
import { get, post } from "../../api/client";
import type { CheckStats, CheckVerdict, UnreviewedPlayer } from "../../api/types";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading, OnlineDot, SilentTag, When } from "../../ui/bits";
import { Button } from "../../ui/Button";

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
    return <p className="text-ink-2">Your role cannot see cases, so it cannot see the results of the checks either.</p>;
  }
  const rules = checks.data?.[0];
  return (
    <div className="flex flex-col gap-8">
      <div className="flex max-w-[68ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Anticheat checks</h2>
        <p className="text-ink-2">
          Flags from the last 30 days, and verdicts from the last 180 days on players a check flagged in the week before
          their case opened. An unjustified case counts as a false alarm. A justified case only confirms a check if the
          punishment was for a reason the catalogue marks as cheating. A verdict for insults says nothing about Reach.
        </p>
        <p className="text-ink-2">
          If a check rarely leads to a case, review it on purpose: look at its players without a case and open a review
          case for them.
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
                <th scope="col" className="py-2 pr-4 font-medium">Verdict</th>
                <th scope="col" className="py-2 font-medium"><span className="sr-only">Players to review</span></th>
              </tr>
            </thead>
            <tbody>
              {checks.data.map((check) => (
                <CheckRow key={`${check.source}:${check.check}`} check={check} />
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

function CheckRow({ check }: { check: CheckStats }) {
  const [open, setOpen] = useState(false);
  return (
    <Fragment>
      <tr className="border-b border-line align-top">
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
        <td className="py-2.5 pr-4 text-right">
          {check.justified}
          {check.otherReasons > 0 ? (
            <span className="block text-[0.8125rem] text-ink-3"
              title="Justified for reasons other than cheating. These do not count for any check.">
              {check.otherReasons} other reasons
            </span>
          ) : null}
        </td>
        <td className="py-2.5 pr-4 text-right">
          {check.unjustified}
          {check.unclear > 0 ? <span className="block text-[0.8125rem] text-ink-3">{check.unclear} unclear</span> : null}
        </td>
        <td className="py-2.5 pr-4 text-right">{check.falseAlarmRate === null ? "–" : percent(check.falseAlarmRate)}</td>
        <td className={`py-2.5 pr-4 text-[0.875rem] ${VERDICTS[check.verdict].style}`}>{VERDICTS[check.verdict].label}</td>
        <td className="py-2 text-right">
          {check.unreviewed > 0 ? (
            <button type="button" aria-expanded={open} onClick={() => setOpen(!open)}
              className="inline-flex items-center gap-1 whitespace-nowrap rounded-md px-2 py-1 text-[0.8125rem]
                text-teal hover:bg-surface-2">
              {check.unreviewed} without a case
              <ChevronDown aria-hidden className={`size-3.5 transition-transform ${open ? "rotate-180" : ""}`} />
            </button>
          ) : null}
        </td>
      </tr>
      {open ? (
        <tr className="border-b border-line">
          <td colSpan={8} className="bg-surface-2/50 px-3 py-3">
            <Unreviewed check={check} />
          </td>
        </tr>
      ) : null}
    </Fragment>
  );
}

/** Players the check flagged lately whom no case judges, each with a way to open a review case. */
function Unreviewed({ check }: { check: CheckStats }) {
  const { can } = useSession();
  const navigate = useNavigate();
  const players = useQuery({
    queryKey: ["checks", check.source, check.check, "unreviewed"],
    queryFn: () => get<UnreviewedPlayer[]>(
      `/checks/${encodeURIComponent(check.source)}/${encodeURIComponent(check.check)}/unreviewed`),
  });
  const open = useMutation({
    mutationFn: (playerId: string) => post<{ id: number }>(`/players/${playerId}/cases`),
    onSuccess: (opened) => navigate(`/cases/${opened.id}`),
  });
  if (players.isPending) {
    return <Loading />;
  }
  if (players.isError) {
    return <ErrorNote error={players.error} />;
  }
  return (
    <div className="flex flex-col gap-2">
      <p className="text-[0.8125rem] text-ink-2">
        Flagged by {check.check} in the last 30 days, with no case to judge it. Its verdict counts for the check like
        any other.
      </p>
      <ul className="m-0 flex list-none flex-col p-0">
        {players.data.map((entry) => (
          <li key={entry.player.id} className="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-line py-2
            last:border-0">
            <span className="flex min-w-[10rem] items-center gap-2">
              <Link to={`/players/${entry.player.id}`} className="font-medium no-underline hover:underline">
                {entry.player.name}
              </Link>
              <OnlineDot online={entry.online} />
            </span>
            <span className="text-[0.8125rem] text-ink-2">
              {entry.flags} {entry.flags === 1 ? "flag" : "flags"}, last <When at={entry.lastAt} />
            </span>
            {can("cases.work") ? (
              <Button size="sm" className="ml-auto" pending={open.isPending && open.variables === entry.player.id}
                onClick={() => open.mutate(entry.player.id)}>
                Open a review case
              </Button>
            ) : null}
          </li>
        ))}
      </ul>
      {open.isError ? <ErrorNote error={open.error} /> : null}
    </div>
  );
}
