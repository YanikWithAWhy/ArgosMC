import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router";
import { get, post } from "../../api/client";
import { keys, usePlayer, usePlayerPunishments } from "../../api/queries";
import type { Address, LinkedAccount, PlayerProfile } from "../../api/types";
import { formatDate, formatDuration } from "../../lib/format";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Facts, Loading, OnlineDot, Section, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Chip } from "../../ui/Chip";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, TextArea } from "../../ui/Field";
import { PriorityBadge, PriorityEye, PriorityTag } from "../../ui/PriorityEye";
import { Tabs, useTab, type Tab } from "../../ui/Tabs";
import { FlagTable } from "./FlagTable";
import { Notes } from "./Notes";
import { PunishmentList, RevokeDialog } from "./PunishmentList";
import { StaffActivity } from "./StaffActivity";
import { Timeline } from "./Timeline";

/** The player file: who they are, how risky right now, and everything that happened, in one timeline. */
export function PlayerPage() {
  const id = useParams().id ?? "";
  const player = usePlayer(id);
  if (player.isPending) {
    return <div className="mx-auto w-full max-w-[1400px] p-6"><Loading label="Loading the player file…" /></div>;
  }
  if (player.isError) {
    return <div className="mx-auto w-full max-w-[1400px] p-6"><ErrorNote error={player.error} /></div>;
  }
  return <PlayerFile key={id} profile={player.data} />;
}

/** Where the player file was opened from, e.g. a case, for the way back. */
interface CameFrom {
  from: string;
  label: string;
}

function PlayerFile({ profile }: { profile: PlayerProfile }) {
  const { can } = useSession();
  const cameFrom = useLocation().state as CameFrom | null;
  const previousNames = profile.names.filter((entry) => entry.name !== profile.name);
  return (
    <article className="mx-auto flex w-full max-w-[1400px] flex-col gap-6 px-4 pb-16 pt-4 lg:px-8">
      {cameFrom?.from ? (
        <Link to={cameFrom.from} className="flex w-fit items-center gap-1 rounded-md px-2 py-1.5 text-ink-2 no-underline
          hover:bg-surface-2 hover:text-ink">
          <ArrowLeft aria-hidden className="size-4" /> Back to {cameFrom.label}
        </Link>
      ) : null}
      <header className="flex flex-wrap items-start gap-x-5 gap-y-3">
        <PriorityBadge score={profile.risk.risk + profile.risk.urgency} priority={profile.risk.priority}
          risk={profile.risk.risk} urgency={profile.risk.urgency}
          breakdown={can("score.breakdown") ? `/players/${profile.id}/breakdown` : null} />
        <div className="flex min-w-[12rem] flex-1 flex-col gap-1.5">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <h1 className="break-all" translate="no">{profile.name}</h1>
            <OnlineDot online={profile.online} />
            {profile.staffRole ? (
              <span className="rounded bg-teal-soft px-1.5 py-0.5 text-xs font-semibold text-teal">
                {profile.staffRole}
              </span>
            ) : null}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <PriorityTag priority={profile.risk.priority} />
            <span className="text-ink-2">
              priority right now. {profile.platform === "bedrock" ? "Bedrock" : "Java"} player
              {profile.online && profile.server ? `, online on ${profile.server}` : ""}.
            </span>
          </div>
          <p className="break-all text-[0.8125rem] text-ink-3">{profile.id}</p>
        </div>
        <PlayerActions profile={profile} />
      </header>

      <div className="grid gap-x-10 gap-y-8 xl:grid-cols-[minmax(0,1fr)_22rem]">
        <PlayerTabs profile={profile} />
        <aside className="flex min-w-0 flex-col gap-8" aria-label="About this player">
          {profile.openCase ? (
            <Section title="Open case" id="player-case">
              <Link to={`/cases/${profile.openCase.id}`} className="flex items-center gap-3 rounded-lg border border-line
                bg-surface p-3 no-underline hover:bg-surface-2">
                <PriorityEye score={profile.openCase.score} priority={profile.openCase.priority} />
                <span className="flex flex-col">
                  <span className="font-semibold">Case #{profile.openCase.id}</span>
                  <span className="flex items-center gap-2 text-[0.8125rem] text-ink-2">
                    <PriorityTag priority={profile.openCase.priority} /> opened <When at={profile.openCase.openedAt} />
                  </span>
                </span>
              </Link>
            </Section>
          ) : null}
          <Section title="Facts" id="player-facts">
            <Facts items={[
              ["First seen", formatDate(profile.firstSeen)],
              ["Last seen", profile.online ? "online now" : <When key="last" at={profile.lastSeen} />],
              ["Played", formatDuration(profile.playtimeSeconds)],
              ["Client", profile.client
                ? `${profile.client.brand ?? "unknown"}${profile.client.version ? `, protocol ${profile.client.version}` : ""}`
                : "unknown"],
              ["Language", profile.client?.locale ?? "unknown"],
              ["Earlier names", previousNames.length > 0 ? previousNames.map((entry) => entry.name).join(", ") : "none"],
              ["Reports", `${profile.counts.reportsAgainst} against, ${profile.counts.reportsFiled} filed`],
            ]} />
          </Section>
          <Notes playerId={profile.id} notes={profile.notes} closed={false} />
        </aside>
      </div>
    </article>
  );
}

/** The long lists of the file, one at a time: what the player did, what they got, and what the team did. */
function PlayerTabs({ profile }: { profile: PlayerProfile }) {
  const { can } = useSession();
  const history = usePlayerPunishments(profile.id);
  const tabs: Tab[] = [
    { id: "activity", label: "Activity" },
    { id: "punishments", label: "Punishments", count: profile.activePunishments.length },
    ...(can("flags.view") ? [{ id: "anticheat", label: "Anticheat", count: profile.flags.length }] : []),
    { id: "team", label: "Team activity" },
    ...(can("players.links") ? [{ id: "links", label: "Linked accounts" }] : []),
    ...(can("players.connections") ? [{ id: "connections", label: "Connections" }] : []),
  ];
  const [tab, setTab] = useTab(tabs);
  return (
    <Tabs tabs={tabs} current={tab} onChange={setTab} label="Player file">
      {tab === "activity" ? (
        <Timeline playerId={profile.id} playerName={profile.name} />
      ) : tab === "punishments" ? (
        history.isPending ? <Loading /> : history.isError ? <ErrorNote error={history.error} />
          : history.data.length === 0 ? <p className="text-ink-2">Never punished.</p>
            : <PunishmentList punishments={history.data} />
      ) : tab === "anticheat" ? (
        <div className="flex flex-col gap-3">
          <p className="text-ink-2">Flags of the last 14 days, per check.</p>
          {profile.flags.length === 0 ? <p className="text-ink-2">No flags.</p> : <FlagTable checks={profile.flags} />}
        </div>
      ) : tab === "team" ? (
        <StaffActivity playerId={profile.id} />
      ) : tab === "links" ? (
        <LinkedAccounts playerId={profile.id} />
      ) : (
        <Addresses playerId={profile.id} />
      )}
    </Tabs>
  );
}

function PlayerActions({ profile }: { profile: PlayerProfile }) {
  const { can } = useSession();
  const navigate = useNavigate();
  const client = useQueryClient();
  const [banning, setBanning] = useState(false);
  const [lifting, setLifting] = useState(false);
  const openCase = useMutation({
    mutationFn: () => post<{ id: number }>(`/players/${profile.id}/cases`),
    onSuccess: (opened) => {
      void client.invalidateQueries({ queryKey: keys.cases });
      navigate(`/cases/${opened.id}`);
    },
  });
  const securityBan = profile.activePunishments.find((punishment) => punishment.type === "SECURITY_BAN");
  const mayOpen = can("cases.take") && !profile.openCase;
  const mayLock = can("punish.security_ban") && !securityBan && !profile.staffRole;
  if (!mayOpen && !mayLock && !securityBan?.mayRevoke) {
    return null;
  }
  return (
    <div className="flex w-full flex-col items-start gap-2 sm:w-auto sm:items-end">
      <div className="flex flex-wrap gap-2 sm:justify-end">
        {mayOpen ? (
          <Button size="sm" pending={openCase.isPending} onClick={() => openCase.mutate()}>Open a case</Button>
        ) : null}
        {securityBan?.mayRevoke ? (
          <Button size="sm" onClick={() => setLifting(true)}>Lift security ban</Button>
        ) : null}
        {mayLock ? (
          <Button size="sm" variant="danger" onClick={() => setBanning(true)}>Security ban</Button>
        ) : null}
      </div>
      {openCase.isError ? <ErrorNote error={openCase.error} /> : null}
      <SecurityBanDialog profile={profile} open={banning} onClose={() => setBanning(false)} />
      <RevokeDialog punishment={lifting ? securityBan ?? null : null} onClose={() => setLifting(false)}
        title={`Lift the security ban of ${profile.name}?`}
        description="The account can join again at once. The case stays open, so someone still decides it." />
    </div>
  );
}

function SecurityBanDialog({ profile, open, onClose }: { profile: PlayerProfile; open: boolean; onClose: () => void }) {
  const client = useQueryClient();
  const [justification, setJustification] = useState("");
  const ban = useMutation({
    mutationFn: () => post<PlayerProfile>(`/players/${profile.id}/security-ban`, { justification }),
    onSuccess: (updated) => {
      client.setQueryData(keys.player(profile.id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      void client.invalidateQueries({ queryKey: keys.playerPunishments(profile.id) });
      setJustification("");
      onClose();
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    ban.mutate();
  }
  return (
    <Dialog open={open} onClose={onClose} title={`Lock ${profile.name}’s account?`}
      description="A security ban is not a punishment. It keeps the account out until its case is decided. The case moves up in the queue every hour.">
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Why does the account need to be locked now?">
          <TextArea value={justification} onChange={(event) => setJustification(event.target.value)} required autoFocus />
        </Field>
        {ban.isError ? <ErrorNote error={ban.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="danger" type="submit" pending={ban.isPending} disabled={!justification.trim()}>
            Lock the account
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}

/** Admins only, after a fresh code, and recorded in the audit log. Argos never has the addresses themselves. */
const STRENGTHS: Record<LinkedAccount["strength"], { label: string; hint: string }> = {
  HIGH: { label: "Strong", hint: "A connection only a few accounts used. Counts as linked." },
  MEDIUM: { label: "Medium", hint: "A connection up to ten accounts used, as in a shared flat or a school." },
  LOW: { label: "Weak", hint: "A VPN, or a connection many accounts used." },
};

/** Accounts that played from the same internet connection. Opening the tab is recorded in the audit log. */
function LinkedAccounts({ playerId }: { playerId: string }) {
  const links = useQuery({
    queryKey: ["player-links", playerId],
    queryFn: () => get<LinkedAccount[]>(`/players/${playerId}/links`),
    staleTime: 60_000,
  });
  return (
    <div className="flex flex-col gap-3">
      <p className="text-ink-2">
        Accounts that played from the same internet connection. Family and friends share connections too, so a link
        alone proves nothing. Looking is recorded in the audit log.
      </p>
      {links.isPending ? <Loading /> : links.isError ? <ErrorNote error={links.error} />
        : links.data.length === 0 ? <p className="text-ink-2">No other account played from this player’s connections.</p> : (
          <div className="overflow-x-auto">
            <table className="dense w-full border-collapse text-left">
              <caption className="sr-only">Linked accounts</caption>
              <thead>
                <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                  <th scope="col" className="py-1.5 pr-4 font-medium">Account</th>
                  <th scope="col" className="py-1.5 pr-4 font-medium">Link</th>
                  <th scope="col" className="py-1.5 font-medium">Shared connection</th>
                </tr>
              </thead>
              <tbody>
                {links.data.map((link) => (
                  <tr key={link.account.id} className="border-b border-line last:border-0">
                    <td className="py-2 pr-4">
                      <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
                        <Link to={`/players/${link.account.id}`} className="font-medium">{link.account.name}</Link>
                        {link.banned ? <Chip tone="p1">Banned</Chip> : null}
                        {link.staffRole ? <Chip tone="teal">{link.staffRole}</Chip> : null}
                        {link.openCase !== null ? (
                          <Link to={`/cases/${link.openCase}`} className="text-[0.8125rem]">Open case #{link.openCase}</Link>
                        ) : null}
                      </span>
                    </td>
                    <td className="py-2 pr-4" title={STRENGTHS[link.strength].hint}>
                      <span className={link.strength === "HIGH" ? "font-semibold" : "text-ink-2"}>
                        {STRENGTHS[link.strength].label}
                      </span>
                    </td>
                    <td className="py-2 text-ink-2">
                      since {formatDate(link.firstSeen)}, last <When at={link.lastSeen} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
    </div>
  );
}

function Addresses({ playerId }: { playerId: string }) {
  const guarded = useStepUp();
  const [addresses, setAddresses] = useState<Address[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [pending, setPending] = useState(false);

  async function load() {
    setPending(true);
    setError(null);
    try {
      setAddresses(await guarded(() => get<Address[]>(`/players/${playerId}/addresses`)));
    } catch (failure) {
      if (!isStepUpCancelled(failure)) {
        setError(failure);
      }
    } finally {
      setPending(false);
    }
  }

  return (
    <div className="flex flex-col gap-3">
      {addresses === null ? (
        <>
          <p className="text-ink-2">
            Country, provider and VPN use of the player’s addresses. Looking is recorded in the audit log.
          </p>
          {error ? <ErrorNote error={error} /> : null}
          <div><Button size="sm" pending={pending} onClick={load}>Show connections</Button></div>
        </>
      ) : addresses.length === 0 ? (
        <p className="text-ink-2">No connections recorded.</p>
      ) : (
        <ul className="m-0 flex list-none flex-col gap-3 p-0">
          {addresses.map((address) => (
            <li key={address.hash} className="flex flex-col gap-0.5">
              <p className="font-medium">
                {address.country ?? "Unknown country"}{address.provider ? `, ${address.provider}` : ""}
                {address.vpn ? <span className="ml-2 text-p2">VPN</span> : null}
              </p>
              <p className="text-[0.8125rem] text-ink-2">
                {address.sessions} {address.sessions === 1 ? "session" : "sessions"}, last <When at={address.lastSeen} />
                {address.sharedWith > 0 ? `, shared with ${address.sharedWith} other ${address.sharedWith === 1 ? "account" : "accounts"}` : ""}
              </p>
              <p className="text-xs text-ink-3">Address key {address.hash}</p>
            </li>
          ))}
        </ul>
      )}
      {addresses?.some((address) => address.country || address.provider) ? (
        <p className="text-[0.8125rem] text-ink-3">
          Country and provider from GeoLite2 data created by MaxMind, available
          from <a className="link" href="https://www.maxmind.com" target="_blank" rel="noreferrer">maxmind.com</a>.
        </p>
      ) : null}
    </div>
  );
}
