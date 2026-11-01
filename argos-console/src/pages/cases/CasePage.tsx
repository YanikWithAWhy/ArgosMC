import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, ChevronLeft, ChevronRight, Gavel, UserRoundPlus } from "lucide-react";
import { useEffect, useState, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { post } from "../../api/client";
import { keys, useCase, useCaseList } from "../../api/queries";
import type { CaseDetail } from "../../api/types";
import { formatDateTime, formatDuration, formatTime, ORIGIN_NAMES, PRIORITY_NAMES, REPORT_CATEGORIES } from "../../lib/format";
import { useSession } from "../../session/session";
import { ErrorNote, Facts, Loading, OnlineDot, Section, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { PriorityBadge } from "../../ui/PriorityEye";
import { Tabs, useTab, type Tab } from "../../ui/Tabs";
import { FlagTable } from "../players/FlagTable";
import { Notes } from "../players/Notes";
import { PunishmentList } from "../players/PunishmentList";
import { MomentDialog, type Moment } from "../players/MomentDialog";
import { Timeline } from "../players/Timeline";
import { CaseChips } from "./CaseChips";
import { CaseDrawer } from "./CaseDrawer";
import { CaseHistory } from "./CaseHistory";
import { ApprovalPanel } from "./ApprovalPanel";
import { AssignDialog } from "./AssignDialog";
import { BlackboxSection } from "./BlackboxSection";
import { EvidenceSection } from "./EvidenceSection";
import { DecidedVerdict, VerdictDialog } from "./VerdictPanel";
import { WaitDialog } from "./WaitDialog";

/** One case on the whole screen. The case list is in the menu; J and K step through the open cases. */
export function CasePage() {
  const id = Number(useParams().id);
  const detail = useCase(id);

  return (
    <div className="mx-auto flex w-full max-w-[1500px] flex-col">
      <CaseBar id={id} />
      {detail.isPending ? (
        <div className="px-4 py-6 lg:px-8"><Loading label="Loading the case…" /></div>
      ) : detail.isError ? (
        <div className="px-4 py-6 lg:px-8"><ErrorNote error={detail.error} /></div>
      ) : (
        // Keyed by case, so a half-written verdict never carries over to the next case.
        <CaseView key={id} detail={detail.data} />
      )}
    </div>
  );
}

/** The menu, the way back, and the neighbours in the open queue. */
function CaseBar({ id }: { id: number }) {
  const navigate = useNavigate();
  const queue = useCaseList("open", "", "", 0);
  const items = queue.data?.items ?? [];
  const index = items.findIndex((row) => row.id === id);
  const previous = index > 0 ? items[index - 1] : undefined;
  const next = index >= 0 ? items[index + 1] : items[0];

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      const target = event.target as HTMLElement;
      if (event.altKey || event.ctrlKey || event.metaKey || target.closest("input, textarea, select, dialog, [contenteditable]")) {
        return;
      }
      const goal = event.key === "j" ? next : event.key === "k" ? previous : undefined;
      if (goal) {
        navigate(`/cases/${goal.id}`);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [next, previous, navigate]);

  return (
    <div className="flex flex-wrap items-center gap-2 border-b border-line px-4 py-2.5 lg:px-8">
      <CaseDrawer />
      <Link to="/" className="flex items-center gap-1 rounded-md px-2 py-1.5 text-ink-2 no-underline hover:bg-surface-2 hover:text-ink">
        <ArrowLeft aria-hidden className="size-4" /> Overview
      </Link>
      <div className="ml-auto flex items-center gap-1">
        <NeighbourLink id={previous?.id} title="Previous open case (K)">
          <ChevronLeft aria-hidden className="size-4" /> Previous
        </NeighbourLink>
        <NeighbourLink id={next?.id} title="Next open case (J)">
          Next <ChevronRight aria-hidden className="size-4" />
        </NeighbourLink>
      </div>
    </div>
  );
}

function NeighbourLink({ id, title, children }: { id: number | undefined; title: string; children: ReactNode }) {
  return id === undefined ? (
    <span className="flex items-center gap-1 px-2 py-1.5 text-ink-3 opacity-60">{children}</span>
  ) : (
    <Link to={`/cases/${id}`} title={title}
      className="flex items-center gap-1 rounded-md px-2 py-1.5 text-ink-2 no-underline hover:bg-surface-2 hover:text-ink">
      {children}
    </Link>
  );
}

function CaseView({ detail }: { detail: CaseDetail }) {
  const { can } = useSession();
  const { summary, player } = detail;
  const closed = summary.status === "CLOSED";
  const back = { from: `/cases/${summary.id}`, label: `case #${summary.id}` };
  return (
    <article className="flex flex-col gap-8 px-4 pb-16 pt-6 lg:px-8">
      <header className="flex flex-wrap items-start gap-x-5 gap-y-4">
        <PriorityBadge score={summary.score} priority={summary.priority} risk={summary.risk} urgency={summary.urgency}
          breakdown={can("score.breakdown") ? `/cases/${summary.id}/breakdown` : null} />
        <div className="flex min-w-[12rem] flex-1 flex-col gap-2">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <h1 className="break-all" translate="no">
              <Link to={`/players/${player.id}`} state={back} className="no-underline hover:underline">{player.name}</Link>
            </h1>
            <OnlineDot online={player.online} />
          </div>
          <CaseChips row={summary} />
          <p className="text-ink-2">
            Case #{summary.id}, {ORIGIN_NAMES[summary.origin]?.toLowerCase() ?? summary.origin}, opened <When at={summary.openedAt} />.
            {closed ? "" : ` ${PRIORITY_NAMES[summary.priority]} priority.`}
          </p>
          {summary.status === "WAITING" ? (
            <p className="rounded-md bg-p3-soft px-3 py-2 text-ink">
              Waiting for {summary.waitingFor}
              {summary.waitingUntil ? `, until ${formatDateTime(summary.waitingUntil)}` : ""}.
            </p>
          ) : null}
        </div>
        {closed ? null : <ApprovalPanel detail={detail} />}
        {closed ? null : <WorkControls detail={detail} />}
      </header>

      <div className="grid gap-x-10 gap-y-8 xl:grid-cols-[minmax(0,1fr)_22rem]">
        <CaseTabs detail={detail} />
        <aside className="flex min-w-0 flex-col gap-8" aria-label="Details">
          {closed ? <DecidedVerdict detail={detail} /> : null}
          <Section title="Player" id="case-player">
            <Facts items={[
              ["Played", formatDuration(player.playtimeSeconds)],
              ["First seen", <When key="first" at={player.firstSeen} />],
              ["Last seen", player.online ? `online${player.server ? ` on ${player.server}` : ""}` : <When key="last" at={player.lastSeen} />],
              ["Edition", player.platform === "bedrock" ? "Bedrock" : "Java"],
              ["Client", player.client?.brand ?? "unknown"],
              ["Earlier", `${player.counts.punishments} punishments, ${Math.max(0, player.counts.cases - 1)} other cases`],
            ]} />
            <Link to={`/players/${player.id}`} state={back} className="link">Open the player file</Link>
          </Section>
          <Section title="Punishments in this case" id="case-punishments">
            {detail.punishments.length === 0 ? <p className="text-ink-2">None yet.</p> : <PunishmentList punishments={detail.punishments} />}
          </Section>
          <Notes playerId={player.id} caseId={summary.id} notes={detail.notes} closed={false} />
        </aside>
      </div>
    </article>
  );
}

/** Evidence first; what the player did, and what happened to the case, a click away. */
function CaseTabs({ detail }: { detail: CaseDetail }) {
  const { summary, player } = detail;
  const back = { from: `/cases/${summary.id}`, label: `case #${summary.id}` };
  const [moment, setMoment] = useState<Moment | null>(null);
  const tabs: Tab[] = [
    { id: "evidence", label: "Evidence", count: detail.reports.length + detail.flags.length },
    { id: "activity", label: "Activity" },
    { id: "history", label: "Case history", count: detail.events.length },
  ];
  const [tab, setTab] = useTab(tabs);
  return (
    <Tabs tabs={tabs} current={tab} onChange={setTab} label="Case">
      {tab === "evidence" ? (
        <div className="flex flex-col gap-8">
          <Section title={`Reports (${detail.reports.length})`} id="case-reports">
            {detail.reports.length === 0 ? (
              <p className="text-ink-2">No reports in this case.</p>
            ) : (
              <ul className="m-0 flex list-none flex-col gap-3 p-0">
                {detail.reports.map((report) => (
                  <li key={report.id} className="flex flex-col gap-0.5 border-l-2 border-line pl-3">
                    <p>
                      <Link to={`/players/${report.reporter.id}`} state={back} className="font-medium">{report.reporter.name}</Link>{" "}
                      <span className="text-ink-2">reported {REPORT_CATEGORIES[report.category] ?? report.category}
                        {report.server ? ` on ${report.server}` : ""}, <When at={report.createdAt} /></span>
                    </p>
                    {report.comment ? <p className="break-words text-ink">“{report.comment}”</p> : null}
                    <div className="flex flex-wrap items-start gap-x-4">
                      <ReportEvidence evidence={report.evidence} />
                      {report.server ? (
                        <button type="button" className="link mt-1 text-[0.8125rem]" onClick={() => setMoment({
                          server: report.server!, at: report.createdAt, playerId: player.id, playerName: player.name,
                        })}>
                          Around this moment
                        </button>
                      ) : null}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </Section>
          <Section title="Anticheat flags" id="case-flags">
            {detail.flags.length === 0 ? <p className="text-ink-2">No flags in this case.</p> : <FlagTable checks={detail.flags} />}
          </Section>
          <EvidenceSection caseId={detail.summary.id} open={detail.summary.status !== "CLOSED"} />
          <BlackboxSection playerId={player.id}
            from={new Date(Date.parse(detail.summary.openedAt) - 14 * 86_400_000).toISOString()}
            to={detail.summary.decidedAt} />
          <MomentDialog key={moment ? `${moment.server}-${moment.at}` : "none"} moment={moment}
            onClose={() => setMoment(null)} />
        </div>
      ) : tab === "activity" ? (
        <Timeline playerId={player.id} playerName={player.name} />
      ) : (
        <CaseHistory events={detail.events} />
      )}
    </Tabs>
  );
}

/** Taking a case, handing it on, parking it, and deciding it. Only whoever has the case decides it. */
function WorkControls({ detail }: { detail: CaseDetail }) {
  const { me, can } = useSession();
  const client = useQueryClient();
  const [deciding, setDeciding] = useState(false);
  const [waiting, setWaiting] = useState(false);
  const [assigning, setAssigning] = useState(false);
  const { summary } = detail;
  const id = summary.id;
  const mine = summary.assignee?.id === me.id;
  const update = (updated: CaseDetail) => {
    client.setQueryData(keys.case(id), updated);
    void client.invalidateQueries({ queryKey: keys.cases });
  };
  const assign = useMutation({
    mutationFn: (assignee: string | null) => post<CaseDetail>(`/cases/${id}/assign`, { assignee }),
    onSuccess: update,
  });
  const resume = useMutation({ mutationFn: () => post<CaseDetail>(`/cases/${id}/resume`), onSuccess: update });
  if (!can("cases.work")) {
    return null;
  }
  const mayAssign = can("cases.assign");
  const needsSenior = summary.securityBan && !can("cases.decide_security_ban");
  return (
    <div className="flex w-full flex-col items-start gap-2 sm:w-auto sm:items-end">
      <div className="flex flex-wrap gap-2 sm:justify-end">
        {mine ? (
          <Button size="sm" variant="quiet" pending={assign.isPending} onClick={() => assign.mutate(null)}>Give back</Button>
        ) : summary.assignee && !mayAssign ? null : (
          <Button size="sm" pending={assign.isPending} onClick={() => assign.mutate(me.id)}>
            {summary.assignee ? `Take over from ${summary.assignee.name}` : "Take case"}
          </Button>
        )}
        {mayAssign ? (
          <Button size="sm" variant="quiet" icon={<UserRoundPlus aria-hidden className="size-4" />}
            onClick={() => setAssigning(true)}>
            Assign to…
          </Button>
        ) : null}
        {summary.status === "WAITING" ? (
          <Button size="sm" variant="quiet" pending={resume.isPending} onClick={() => resume.mutate()}>Resume</Button>
        ) : (
          <Button size="sm" variant="quiet" onClick={() => setWaiting(true)}>Put on hold</Button>
        )}
        <Button size="sm" variant="primary" disabled={!mine || needsSenior} onClick={() => setDeciding(true)}
          icon={<Gavel aria-hidden className="size-4" />}>
          Verdict
        </Button>
      </div>
      {!mine ? <p className="text-[0.8125rem] text-ink-3">
        {summary.assignee ? `${summary.assignee.name} has this case; only they decide it.` : "Take the case to decide it."}
      </p> : needsSenior ? <p className="text-[0.8125rem] text-ink-3">Your role does not decide cases with a security ban.</p>
        : null}
      {assign.isError || resume.isError ? <ErrorNote error={assign.error ?? resume.error} /> : null}
      <VerdictDialog detail={detail} open={deciding} onClose={() => setDeciding(false)} />
      <WaitDialog caseId={id} open={waiting} onClose={() => setWaiting(false)} />
      {mayAssign ? <AssignDialog detail={detail} open={assigning} onClose={() => setAssigning(false)} /> : null}
    </div>
  );
}

interface Snapshot {
  name?: string;
  world?: string;
  x?: number;
  y?: number;
  z?: number;
  ping?: number;
  chat?: { time?: number; message?: string }[];
}

/** What the Agent saw when the report came in: where the player was, and their last chat lines. */
function ReportEvidence({ evidence }: { evidence: unknown }) {
  const target = (evidence as { target?: Snapshot } | null)?.target;
  if (!target) {
    return null;
  }
  const chat = Array.isArray(target.chat) ? target.chat : [];
  return (
    <details className="mt-1">
      <summary className="text-[0.8125rem] text-teal">What the server saw</summary>
      <div className="mt-1.5 flex flex-col gap-2 rounded-md bg-surface-2 p-3 text-[0.875rem]">
        {target.world ? (
          <p className="text-ink-2">
            {target.name} was in {target.world} at {target.x}, {target.y}, {target.z}
            {target.ping !== undefined ? ` with ${target.ping} ms ping` : ""}.
          </p>
        ) : null}
        {chat.length > 0 ? (
          <ol className="m-0 flex list-none flex-col gap-0.5 p-0">
            {chat.map((line, index) => (
              <li key={index} className="break-words">
                {line.time ? <span className="mr-2 text-ink-3">{formatTime(new Date(line.time).toISOString())}</span> : null}
                {line.message}
              </li>
            ))}
          </ol>
        ) : (
          <p className="text-ink-3">{target.name ?? "The player"} wrote nothing in chat before the report.</p>
        )}
      </div>
    </details>
  );
}
