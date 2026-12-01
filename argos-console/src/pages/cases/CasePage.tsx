import { ChevronDown } from "lucide-react";
import { useId, useMemo, useState, type ReactNode } from "react";
import { Link, useParams } from "react-router";
import { useCase } from "../../api/queries";
import { useSession } from "../../session/session";
import type { CaseDetail, Report } from "../../api/types";
import { formatTime, REPORT_CATEGORIES } from "../../lib/format";
import {
  EmptyLine, ErrorNote, Facts, Item, ItemActions, ItemList, Loading, Meta, Section, TextButton, Well, When,
} from "../../ui/bits";
import { Chip } from "../../ui/Chip";
import { Tabs, useTab, type Tab } from "../../ui/Tabs";
import type { GraphMarker, Range } from "../players/ActivityGraph";
import { FlagTable } from "../players/FlagTable";
import { MomentDialog, type Moment } from "../players/MomentDialog";
import { Timeline } from "../players/Timeline";
import { useRecordings } from "./BlackboxSection";
import { CaseFeed } from "./CaseFeed";
import { CaseHeader } from "./CaseHeader";
import { CaseMedia } from "./CaseMedia";
import { CaseSidebar, type Back } from "./CaseSidebar";
import { CaseState } from "./CaseState";
import { useEvidence } from "./EvidenceSection";

/*
 * A case answers five questions, each in one place: what is the state and what do I do next (the case bar and the
 * notices under it), what speaks against the player (Evidence), what happened (Player activity), who did and said
 * what (History & notes), and who the player is and why the case ranks where it does (the side column). Every part
 * is a Section, every list an ItemList, so new parts slot in looking like the rest.
 */

/** Recordings and the player's activity reach this far back before the case opened. */
const BEFORE_CASE_MS = 14 * 86_400_000;
/** The activity window runs on this long after the verdict. */
const AFTER_VERDICT_MS = 86_400_000;

const backTo = (caseId: number): Back => ({ from: `/cases/${caseId}`, label: `case #${caseId}` });

/** One case on the whole screen. The case list is in the menu; J and K step through the open cases. */
export function CasePage() {
  const id = Number(useParams().id);
  const detail = useCase(id);

  return (
    <div className="mx-auto flex w-full max-w-[1500px] flex-col">
      {/* Keyed by case, so a half-written verdict never carries over to the next case. */}
      {/* Each its own key: two siblings with the same key would leave the old bar standing on the next case. */}
      <CaseHeader key={`bar-${id}`} id={id} detail={detail.data} back={backTo(id)} />
      {detail.isPending ? (
        <div className="px-4 py-6 lg:px-8"><Loading label="Loading the case…" /></div>
      ) : detail.isError ? (
        <div className="px-4 py-6 lg:px-8"><ErrorNote error={detail.error} /></div>
      ) : (
        <CaseView key={`view-${id}`} detail={detail.data} />
      )}
    </div>
  );
}

function CaseView({ detail }: { detail: CaseDetail }) {
  const back = backTo(detail.summary.id);
  return (
    <article className="flex flex-col gap-6 px-4 pb-16 pt-5 lg:px-8">
      <CaseState detail={detail} />
      <div className="grid gap-x-10 gap-y-10 xl:grid-cols-[minmax(0,1fr)_22rem]">
        <CaseTabs detail={detail} back={back} />
        <CaseSidebar detail={detail} back={back} />
      </div>
    </article>
  );
}

/** Evidence first; what the player did, and what happened to the case, a click away. */
function CaseTabs({ detail, back }: { detail: CaseDetail; back: Back }) {
  const { can } = useSession();
  const { summary, player } = detail;
  const [moment, setMoment] = useState<Moment | null>(null);
  const from = new Date(Date.parse(summary.openedAt) - BEFORE_CASE_MS).toISOString();
  const recordings = useRecordings(player.id, from, summary.decidedAt);
  const evidence = useEvidence(summary.id);
  const media = (recordings.data?.length ?? 0) + (evidence.data?.length ?? 0);
  const tabs: Tab[] = [
    { id: "evidence", label: "Evidence", count: detail.reports.length + detail.flags.length + media },
    { id: "activity", label: "Player activity" },
    { id: "history", label: "History & notes", count: detail.events.length + detail.notes.length },
  ];
  const [tab, setTab] = useTab(tabs);
  const around = useMemo<Range>(() => {
    const decided = summary.decidedAt ? Date.parse(summary.decidedAt) : null;
    return {
      from: Date.parse(summary.openedAt) - BEFORE_CASE_MS,
      to: decided === null ? Date.now() : Math.min(Date.now(), decided + AFTER_VERDICT_MS),
      label: "Around the case",
    };
  }, [summary.openedAt, summary.decidedAt]);
  const markers = useMemo<GraphMarker[]>(() => [
    { at: summary.openedAt, label: "Case opened" },
    ...(summary.decidedAt ? [{ at: summary.decidedAt, label: "Verdict" }] : []),
  ], [summary.openedAt, summary.decidedAt]);
  const flagged = detail.flags.reduce((sum, check) => sum + check.flags, 0);
  return (
    <Tabs tabs={tabs} current={tab} onChange={setTab} label="Case">
      {tab === "evidence" ? (
        <div className="flex flex-col gap-9">
          <Section title="Reports" count={detail.reports.length} id="case-reports">
            {detail.reports.length === 0 ? (
              <EmptyLine>Nobody reported {player.name} in this case.</EmptyLine>
            ) : (
              <ItemList>
                {detail.reports.map((report) => (
                  <ReportItem key={report.id} report={report} back={back}
                    onMoment={(server) => setMoment({ server, at: report.createdAt, playerId: player.id, playerName: player.name })} />
                ))}
              </ItemList>
            )}
          </Section>
          {can("flags.view") ? (
            <Section title="Anticheat flags" count={detail.flags.length} id="case-flags"
              description={detail.flags.length === 0 ? undefined
                : `The anticheat flagged ${player.name} ${flagged === 1 ? "once" : `${flagged.toLocaleString("en-GB")} times`}, `
                  + `for ${detail.flags.length === 1 ? "one suspected cheat" : `${detail.flags.length} suspected cheats`}.`}>
              {detail.flags.length === 0
                ? <EmptyLine>The anticheat did not flag {player.name} in this case.</EmptyLine>
                : <FlagTable checks={detail.flags} />}
            </Section>
          ) : null}
          <CaseMedia caseId={summary.id} open={summary.status !== "CLOSED"} recordings={recordings} evidence={evidence} />
          <MomentDialog key={moment ? `${moment.server}-${moment.at}` : "none"} moment={moment}
            onClose={() => setMoment(null)} />
        </div>
      ) : tab === "activity" ? (
        <Timeline playerId={player.id} playerName={player.name} caseId={summary.id} around={around} markers={markers} />
      ) : (
        <CaseFeed detail={detail} />
      )}
    </Tabs>
  );
}

/** One report: what kind, who sent it and what they wrote, with what the server recorded at that moment. */
function ReportItem({ report, back, onMoment }: { report: Report; back: Back; onMoment: (server: string) => void }) {
  const { can } = useSession();
  const moment = report.server && can("players.moment") ? report.server : null;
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
      {snapshot || moment ? (
        <ItemActions>
          {snapshot ? (
            <TextButton aria-expanded={logOpen} aria-controls={logId} onClick={() => setLogOpen(!logOpen)}>
              Server log
              <ChevronDown aria-hidden className={`size-4 transition-transform ${logOpen ? "rotate-180" : ""}`} />
            </TextButton>
          ) : null}
          {moment ? (
            <TextButton onClick={() => onMoment(moment)}>Around this moment</TextButton>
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
    facts.push([<span key="ping" title="Delay of the player’s connection, in milliseconds">Connection delay</span>,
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
    <Well title={`Server log for ${name} at the time of the report`}>
      <Facts items={facts} />
    </Well>
  );
}
