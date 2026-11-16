import { useQuery } from "@tanstack/react-query";
import { ChevronDown } from "lucide-react";
import { useId, useState } from "react";
import { Link } from "react-router";
import { get } from "../../api/client";
import type { CaseDetail, CaseOrigin, Factor } from "../../api/types";
import { countOf, formatDuration } from "../../lib/format";
import { useSession } from "../../session/session";
import { EmptyLine, ErrorNote, Facts, Loading, Meta, Section, TEXT_ACTION, TextButton, When } from "../../ui/bits";
import { FactorList } from "../../ui/FactorList";
import { PunishmentList } from "../players/PunishmentList";

/** Where the player file's back link leads. */
export interface Back {
  from: string;
  label: string;
}

/** How a case came about, after "Opened 3 hours ago". */
const ORIGIN_SENTENCES: Record<CaseOrigin, string> = {
  REPORT: "after players reported",
  FLAGS: "after the anticheat flagged the player",
  SECURITY_BAN: "when Argos locked the account with a security ban",
  STAFF: "by a member of staff",
  PANOPTES: "after a chat message broke a rule of the chat filter (Panoptes)",
};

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

/** Why the case is where it is in the queue, who the player is, and what the case gave. */
export function CaseSidebar({ detail, back }: { detail: CaseDetail; back: Back }) {
  const { summary, player } = detail;
  const closed = summary.status === "CLOSED";
  return (
    <aside aria-label="About the case" className="flex min-w-0 flex-col gap-8 xl:sticky xl:self-start
      xl:top-[calc(var(--top-bar-height,0px)+var(--case-bar-height,0px)+1.25rem)]">
      <Section title="General information" id="case-general">
        <p>Opened <When at={summary.openedAt} /> {ORIGIN_SENTENCES[summary.origin] ?? ""}.</p>
        <Facts items={[
          [<span key="risk" title="How likely it is that the player broke the rules">Risk</span>, summary.risk],
          [<span key="urgency" title="How soon someone should look">Urgency</span>, summary.urgency],
          ["Score", `${summary.score}, the two together`],
        ]} />
        <Breakdown caseId={summary.id} />
      </Section>
      <Section title="Player" id="case-player"
        actions={<Link to={`/players/${player.id}`} state={back} className={TEXT_ACTION}>Open player file</Link>}>
        <Facts items={[
          ["Playtime", formatDuration(player.playtimeSeconds)],
          ["First joined", <When key="first" at={player.firstSeen} />],
          ["Last seen", player.online ? `Online now${player.server ? ` on ${player.server}` : ""}`
            : <When key="last" at={player.lastSeen} />],
          ["Edition", player.platform === "bedrock" ? "Bedrock" : "Java"],
          ["Game client", clientName(player.client?.brand)],
          ["Before this case", capitalize(`${countOf(player.counts.punishments, "punishment")}, `
            + countOf(Math.max(0, player.counts.cases - 1), "other case"))],
        ]} />
      </Section>
      <Section title="Punishments from this case" count={detail.punishments.length} id="case-punishments">
        {detail.punishments.length === 0 ? (
          <EmptyLine>{closed ? "This case gave no punishments." : "None yet. They come with the verdict."}</EmptyLine>
        ) : <PunishmentList punishments={detail.punishments} caseId={summary.id} />}
      </Section>
    </aside>
  );
}

/** The score breakdown, for roles that may see it. It loads only when opened: every look is written to the audit log. */
function Breakdown({ caseId }: { caseId: number }) {
  const { can } = useSession();
  const [open, setOpen] = useState(false);
  const regionId = useId();
  const path = `/cases/${caseId}/breakdown`;
  const factors = useQuery({
    queryKey: ["breakdown", path],
    queryFn: () => get<Factor[]>(path),
    enabled: open,
    staleTime: 60_000,
  });
  if (!can("score.breakdown")) {
    return null;
  }
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <TextButton aria-expanded={open} aria-controls={regionId} onClick={() => setOpen(!open)}>
          Score breakdown
          <ChevronDown aria-hidden className={`size-4 transition-transform ${open ? "rotate-180" : ""}`} />
        </TextButton>
        {open ? null : <Meta>Opening it is recorded in the audit log.</Meta>}
      </div>
      <div id={regionId} hidden={!open}>
        {open ? (factors.isPending ? <Loading label="Working out the score…" />
          : factors.isError ? <ErrorNote error={factors.error} />
          : <FactorList factors={factors.data} />) : null}
      </div>
    </div>
  );
}
