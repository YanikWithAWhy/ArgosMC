import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, ChevronDown, ChevronLeft, ChevronRight, Clock, Gavel, UserRoundPlus } from "lucide-react";
import { useEffect, useId, useState, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { post } from "../../api/client";
import { keys, useCase, useCaseList } from "../../api/queries";
import type { CaseDetail, CaseOrigin, Report } from "../../api/types";
import { formatDateTime, formatDuration, formatTime, REPORT_CATEGORIES } from "../../lib/format";
import { useSession } from "../../session/session";
import {
  EmptyLine, ErrorNote, Facts, Item, ItemActions, ItemList, Loading, Meta, Notice, OnlineDot, Section, TEXT_ACTION,
  TextButton, Well, When,
} from "../../ui/bits";
import { Button, buttonClass } from "../../ui/Button";
import { Chip } from "../../ui/Chip";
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

/*
 * The case view follows one plan: a header with the player, the case's labels and what can be done with it; then the
 * evidence in tabs on the left and the facts around it on the right. Every part is a Section, every list of reports,
 * punishments or notes an ItemList, so new parts slot in looking like the rest.
 */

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
    <nav aria-label="Case navigation" className="flex flex-wrap items-center gap-2 border-b border-line px-4 py-2.5 lg:px-8">
      <CaseDrawer />
      <Link to="/" className={buttonClass("quiet", "sm")}>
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
    </nav>
  );
}

function NeighbourLink({ id, title, children }: { id: number | undefined; title: string; children: ReactNode }) {
  return id === undefined ? (
    <span aria-disabled="true" className={`${buttonClass("quiet", "sm")} cursor-default opacity-55 hover:bg-transparent`}>
      {children}
    </span>
  ) : (
    <Link to={`/cases/${id}`} title={title} className={buttonClass("quiet", "sm")}>{children}</Link>
  );
}

/** How a case came about, after "opened 3 hours ago". */
const ORIGIN_SENTENCES: Record<CaseOrigin, string> = {
  REPORT: "after players reported",
  FLAGS: "after the anticheat flagged the player",
  SECURITY_BAN: "when Argos locked the account with a security ban",
  STAFF: "by a member of staff",
  PANOPTES: "after a chat message broke a rule of the chat filter (Panoptes)",
};

/** Where the player file's back link leads. */
interface Back {
  from: string;
  label: string;
}

const backTo = (caseId: number): Back => ({ from: `/cases/${caseId}`, label: `case #${caseId}` });

function CaseView({ detail }: { detail: CaseDetail }) {
  const { can } = useSession();
  const { summary, player } = detail;
  const closed = summary.status === "CLOSED";
  const back = backTo(summary.id);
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
            Case #{summary.id}, opened <When at={summary.openedAt} /> {ORIGIN_SENTENCES[summary.origin] ?? ""}.
          </p>
          {summary.status === "WAITING" ? (
            <Notice tone="hold" icon={<Clock aria-hidden className="text-p3" />}>
              <p>
                On hold{summary.waitingUntil ? ` until ${formatDateTime(summary.waitingUntil)}` : ""}, waiting for:{" "}
                {summary.waitingFor ?? "something"}
              </p>
            </Notice>
          ) : null}
        </div>
        {closed ? null : <ApprovalPanel detail={detail} />}
        {closed ? null : <WorkControls detail={detail} />}
      </header>

      <div className="grid gap-x-10 gap-y-8 xl:grid-cols-[minmax(0,1fr)_22rem]">
        <CaseTabs detail={detail} />
        <aside className="flex min-w-0 flex-col gap-8" aria-label="About the case">
          {closed ? <DecidedVerdict detail={detail} /> : null}
          <Section title="Player" id="case-player"
            actions={<Link to={`/players/${player.id}`} state={back} className={TEXT_ACTION}>Open player file</Link>}>
            <Facts items={[
              ["Playtime", formatDuration(player.playtimeSeconds)],
              ["First joined", <When key="first" at={player.firstSeen} />],
              ["Last seen", player.online ? `Online now${player.server ? ` on ${player.server}` : ""}`
                : <When key="last" at={player.lastSeen} />],
              ["Edition", player.platform === "bedrock" ? "Bedrock" : "Java"],
              ["Game client", clientName(player.client?.brand)],
              ["Before this case", capitalize(`${plural(player.counts.punishments, "punishment")}, `
                + plural(Math.max(0, player.counts.cases - 1), "other case"))],
            ]} />
          </Section>
          <Section title="Punishments from this case" count={detail.punishments.length} id="case-punishments">
            {detail.punishments.length === 0 ? (
              <EmptyLine>{closed ? "This case gave no punishments." : "None yet. They come with the verdict."}</EmptyLine>
            ) : <PunishmentList punishments={detail.punishments} caseId={summary.id} />}
          </Section>
          <Notes playerId={player.id} caseId={summary.id} notes={detail.notes} closed={false} />
        </aside>
      </div>
    </article>
  );
}

/** "no punishments", "1 punishment", "3 punishments" */
function plural(count: number, noun: string): string {
  return count === 0 ? `no ${noun}s` : count === 1 ? `1 ${noun}` : `${count} ${noun}s`;
}

const capitalize = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);

const MODDED = new Set(["fabric", "forge", "neoforge", "quilt"]);

/** The game client the player joined with, e.g. "vanilla" → "Vanilla, without mods". */
function clientName(brand: string | null | undefined): string {
  if (!brand) {
    return "Unknown";
  }
  const name = capitalize(brand);
  return brand === "vanilla" ? `${name}, without mods` : MODDED.has(brand.toLowerCase()) ? `${name}, with mods` : name;
}

/** Evidence first; what the player did, and what happened to the case, a click away. */
function CaseTabs({ detail }: { detail: CaseDetail }) {
  const { summary, player } = detail;
  const [moment, setMoment] = useState<Moment | null>(null);
  const tabs: Tab[] = [
    { id: "evidence", label: "Evidence", count: detail.reports.length + detail.flags.length },
    { id: "activity", label: "Player activity" },
    { id: "history", label: "Case history", count: detail.events.length },
  ];
  const [tab, setTab] = useTab(tabs);
  const flagged = detail.flags.reduce((sum, check) => sum + check.flags, 0);
  return (
    <Tabs tabs={tabs} current={tab} onChange={setTab} label="Case">
      {tab === "evidence" ? (
        <div className="flex flex-col gap-8">
          <Section title="Reports" count={detail.reports.length} id="case-reports">
            {detail.reports.length === 0 ? (
              <EmptyLine>Nobody reported {player.name} in this case.</EmptyLine>
            ) : (
              <ItemList>
                {detail.reports.map((report) => (
                  <ReportItem key={report.id} report={report} back={backTo(summary.id)}
                    onMoment={(server) => setMoment({ server, at: report.createdAt, playerId: player.id, playerName: player.name })} />
                ))}
              </ItemList>
            )}
          </Section>
          <Section title="Anticheat flags" id="case-flags" description={detail.flags.length === 0 ? undefined
            : `The anticheat flagged ${player.name} ${flagged === 1 ? "once" : `${flagged} times`}, for `
              + `${detail.flags.length === 1 ? "one suspected cheat" : `${detail.flags.length} suspected cheats`}.`}>
            {detail.flags.length === 0
              ? <EmptyLine>The anticheat did not flag {player.name} in this case.</EmptyLine>
              : <FlagTable checks={detail.flags} />}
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

/** One report: what kind, who sent it and what they wrote, with what the server recorded at that moment. */
function ReportItem({ report, back, onMoment }: { report: Report; back: Back; onMoment: (server: string) => void }) {
  const [logOpen, setLogOpen] = useState(false);
  const logId = useId();
  const snapshot = (report.evidence as { target?: Snapshot } | null)?.target;
  return (
    <Item>
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <Chip>{REPORT_CATEGORIES[report.category] ?? report.category}</Chip>
        <span className="text-ink-2">
          reported by{" "}
          <Link to={`/players/${report.reporter.id}`} state={back} className="font-medium text-ink">
            {report.reporter.name}
          </Link>
        </span>
      </div>
      {report.comment ? <p className="break-words">“{report.comment}”</p> : null}
      <Meta>{report.server ? <>On the {report.server} server, </> : null}<When at={report.createdAt} /></Meta>
      {snapshot || report.server ? (
        <ItemActions>
          {snapshot ? (
            <TextButton aria-expanded={logOpen} aria-controls={logId} onClick={() => setLogOpen(!logOpen)}>
              Server log
              <ChevronDown aria-hidden className={`size-4 transition-transform ${logOpen ? "rotate-180" : ""}`} />
            </TextButton>
          ) : null}
          {report.server ? (
            <TextButton onClick={() => onMoment(report.server!)}>Around this moment</TextButton>
          ) : null}
        </ItemActions>
      ) : null}
      {snapshot ? (
        <div id={logId} hidden={!logOpen} className="pt-1">
          {logOpen ? <ServerLog snapshot={snapshot} /> : null}
        </div>
      ) : null}
    </Item>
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

/** What the server recorded about the reported player when the report came in: where they were, what they wrote. */
function ServerLog({ snapshot }: { snapshot: Snapshot }) {
  const name = snapshot.name ?? "The player";
  const chat = Array.isArray(snapshot.chat) ? snapshot.chat : [];
  const facts: [ReactNode, ReactNode][] = [];
  if (snapshot.world) {
    facts.push(["World", snapshot.world]);
    facts.push(["Position", `X ${Math.round(snapshot.x ?? 0)}, Y ${Math.round(snapshot.y ?? 0)}, Z ${Math.round(snapshot.z ?? 0)}`]);
  }
  if (snapshot.ping !== undefined) {
    facts.push([<span key="ping" title="How long the player’s connection takes to answer">Connection delay</span>,
      `${snapshot.ping} ms`]);
  }
  facts.push(["Chat before", chat.length === 0 ? <span key="chat" className="text-ink-2">{name} wrote nothing.</span> : (
    <ol key="chat" className="m-0 flex list-none flex-col gap-0.5 p-0">
      {chat.map((line, index) => (
        <li key={index} className="break-words">
          {line.time ? <span className="mr-2 text-[0.8125rem] text-ink-3">{formatTime(new Date(line.time).toISOString())}</span> : null}
          {line.message}
        </li>
      ))}
    </ol>
  )]);
  return (
    <Well title={`What the server recorded about ${name} when the report came in`}>
      <Facts items={facts} />
    </Well>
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
          <Button size="sm" variant="quiet" pending={resume.isPending} onClick={() => resume.mutate()}>Take off hold</Button>
        ) : (
          <Button size="sm" variant="quiet" onClick={() => setWaiting(true)}>Put on hold</Button>
        )}
        <Button size="sm" variant="primary" disabled={!mine || needsSenior} onClick={() => setDeciding(true)}
          icon={<Gavel aria-hidden className="size-4" />}>
          Give verdict
        </Button>
      </div>
      {!mine ? (
        <Meta>{summary.assignee ? `${summary.assignee.name} has this case; only they decide it.` : "Take the case to decide it."}</Meta>
      ) : needsSenior ? <Meta>Your role cannot decide cases with a security ban.</Meta> : null}
      {assign.isError || resume.isError ? <ErrorNote error={assign.error ?? resume.error} /> : null}
      <VerdictDialog detail={detail} open={deciding} onClose={() => setDeciding(false)} />
      <WaitDialog caseId={id} open={waiting} onClose={() => setWaiting(false)} />
      {mayAssign ? <AssignDialog detail={detail} open={assigning} onClose={() => setAssigning(false)} /> : null}
    </div>
  );
}
