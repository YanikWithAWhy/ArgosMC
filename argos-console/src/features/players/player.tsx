import { useInfiniteQuery } from "@tanstack/react-query";
import { FolderPlus, NotebookPen, ShieldAlert } from "lucide-react";
import { useState } from "react";
import { useNavigate, useParams, useSearchParams } from "react-router";
import type { Address, AuditPage, CaseRow, LinkedAccount, PlayerProfile, RecordingSummary, Visits } from "../../core/contract";
import { isCoreError, read, search, send } from "../../core/http";
import { useProof } from "../../core/proof";
import { keyOf, useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { Ago, When, dateOnly, span } from "../../core/time";
import { clientName, names, platformName, plural } from "../../core/words";
import { useAsk } from "../../kit/ask";
import { Button, ButtonLink, Copy } from "../../kit/button";
import { Fact, Facts, Page, Panel, Row, Table, Tag } from "../../kit/data";
import { Go, Mods, Online, PlayerLink, PriorityMark, PunishmentName, PunishmentState } from "../../kit/marks";
import { Empty, Failure, Loaded, Note, Waiting } from "../../kit/state";
import { Tabs } from "../../kit/tabs";
import { punishmentPage } from "../../shell/places";
import { AuditList } from "../auditList";
import { Notes } from "../cases/notes";
import { ScoreFacts } from "../cases/side";
import { Checks } from "../cases/signals";
import { CaseTable } from "../cases/table";
import { PunishmentList } from "../punishments";
import { Activity } from "./activity";
import { Recordings } from "./recordings";

type View = "activity" | "visits" | "cases" | "punishments" | "notes" | "recordings" | "accounts" | "staff";
const VIEWS: View[] = ["activity", "visits", "cases", "punishments", "notes", "recordings", "accounts", "staff"];

export function Player() {
  const { id = "" } = useParams();
  const profile = useCore<PlayerProfile>(`/players/${id}`, { every: 20 });
  if (profile.data) {
    return <Record key={profile.data.id} player={profile.data} />;
  }
  return (
    <Page title="Player" tab="Player">
      {isCoreError(profile.error, "unknown_player", "not_found", "invalid_request")
        ? <Empty title="Argos does not know this player" action={<ButtonLink to="/players">Search players</ButtonLink>}>They have never joined the network, or their data was deleted.</Empty>
        : profile.isError ? <Failure error={profile.error} retry={() => void profile.refetch()} /> : <Waiting lines={9} />}
    </Page>
  );
}

function Record({ player }: { player: PlayerProfile }) {
  const { may } = useSession();
  const [params, setParams] = useSearchParams();
  const view = VIEWS.find((one) => one === params.get("view")) ?? "activity";
  const recordings = useCore<RecordingSummary[]>(`/players/${player.id}/blackbox`, { every: 60 });
  const bans = player.activePunishments;
  return (
    <Page
      tab={player.name}
      title={player.name}
      about={(
        <span className="line gap-4">
          <Online online={player.online} label />
          <span>{player.online ? (player.server ? `on ${player.server}` : null) : <>Last seen <Ago at={player.lastSeen} /></>}</span>
          <span>{platformName(player.platform)}</span>
          {player.staffRole ? <Tag tone="medium">{player.staffRole}</Tag> : null}
          {player.openCase ? <PriorityMark priority={player.risk.priority} /> : null}
        </span>
      )}
      actions={<Moves player={player} />}
    >
      {bans.length ? (
        <Note tone="critical" icon={ShieldAlert}>
          <ul className="stack gap-1">
            {bans.map((one) => (
              <li key={one.id} className="line gap-3"><PunishmentName type={one.type} /><Go to={punishmentPage(one.id)} className="soft">{names(one.reasons) || one.justification}</Go><PunishmentState punishment={one} /></li>
            ))}
          </ul>
        </Note>
      ) : null}
      <div className="case">
        <div>
          <Panel>
            <Tabs<View> label="About this player" value={view}
              onChange={(next) => setParams(next === "activity" ? {} : { view: next }, { replace: true, preventScrollReset: true })}
              tabs={[
                { value: "activity", label: "Activity" },
                { value: "visits", label: "Visits" },
                { value: "cases", label: "Cases", count: player.counts.cases },
                { value: "punishments", label: "Punishments", count: player.counts.punishments },
                { value: "notes", label: "Notes", count: player.notes.length },
                { value: "recordings", label: "Black box", count: recordings.data?.length },
                ...(may("players.links") || may("players.connections") ? [{ value: "accounts" as const, label: "Accounts" }] : []),
                { value: "staff", label: "Staff actions" },
              ]}>
              {view === "activity" ? <Activity player={player} />
                : view === "visits" ? <VisitList player={player.id} />
                  : view === "cases" ? <Cases player={player.id} />
                    : view === "punishments" ? <PunishmentList player={player.id} />
                      : view === "notes" ? <Notes notes={player.notes} path={`/players/${player.id}/notes`} refresh={[`/players/${player.id}`]} />
                        : view === "recordings" ? <Recordings query={recordings} />
                          : view === "accounts" ? <Accounts player={player} />
                            : <StaffActions player={player} />}
            </Tabs>
          </Panel>
        </div>
        <div className="case-side">
          <Panel title="About">
            <Facts>
              <Fact label="Playtime">{span(player.playtimeSeconds)}</Fact>
              <Fact label="First seen"><When at={player.firstSeen} /></Fact>
              <Fact label="Last seen">{player.online ? "Now" : <When at={player.lastSeen} />}</Fact>
              <Fact label="Reports">{player.counts.reportsAgainst} against, {player.counts.reportsFiled} by them</Fact>
              {player.client ? (
                <Fact label="Client">
                  {[player.client.brand ? clientName(player.client.brand) : null, player.client.version, player.client.locale].filter(Boolean).join(", ") || "Unknown"} <Mods brand={player.client.brand} />
                </Fact>
              ) : null}
              {player.names.length > 1 ? (
                <Fact label="Names">
                  <ul>{player.names.map((one) => <li key={`${one.name}-${one.from}`}>{one.name} <span className="muted small">since {dateOnly(one.from)}</span></li>)}</ul>
                </Fact>
              ) : null}
              <Fact label="UUID"><code>{player.id}</code><Copy text={player.id} label="Copy UUID" /></Fact>
            </Facts>
          </Panel>
          <ScoreFacts row={{ id: 0, score: player.risk.risk + player.risk.urgency, risk: player.risk.risk, urgency: player.risk.urgency }}
            mayExplain={may("score.breakdown")} path={`/players/${player.id}/breakdown`} />
          {player.flags.length ? <Panel title="Anticheat"><div className="checks-narrow"><Checks flags={player.flags} /></div></Panel> : null}
        </div>
      </div>
    </Page>
  );
}

function Moves({ player }: { player: PlayerProfile }) {
  const { may } = useSession();
  const ask = useAsk();
  const navigate = useNavigate();
  const refresh = [`/players/${player.id}`, "/players", "/cases", "/dashboard", "/punishments"];
  const open = useAction(() => send<{ id: number }>(`/players/${player.id}/cases`), {
    done: ({ id }) => `Case #${id} opened`, refresh, then: ({ id }) => void navigate(`/cases/${id}`),
  });
  const ban = useAction(async () => {
    const justification = await ask({
      title: `Lock ${player.name} out now?`,
      body: "A security ban removes the player at once and holds until someone decides the case.",
      action: "Issue security ban", danger: true,
      reason: { label: "What did you see?", required: true, max: 500 },
    });
    return send(`/players/${player.id}/security-ban`, { justification });
  }, { done: `${player.name} is locked out`, refresh });
  const banned = player.activePunishments.some(({ type }) => type === "BAN" || type === "IP_BAN" || type === "SECURITY_BAN");
  return (
    <>
      {player.openCase ? <ButtonLink tone="primary" to={`/cases/${player.openCase.id}`}>Open case #{player.openCase.id}</ButtonLink>
        : may("cases.take") ? <Button icon={FolderPlus} busy={open.isPending} onClick={() => open.mutate()}>Open a case</Button> : null}
      {may("punish.security_ban") && !banned ? <Button icon={ShieldAlert} busy={ban.isPending} onClick={() => ban.mutate()}>Security ban</Button> : null}
      {may("notes.write") ? <ButtonLink tone="quiet" icon={NotebookPen} to="?view=notes" preventScrollReset>Write a note</ButtonLink> : null}
    </>
  );
}

function Cases({ player }: { player: string }) {
  const query = useCore<CaseRow[]>(`/players/${player}/cases`);
  return (
    <Loaded query={query} lines={4}>
      {(rows) => rows.length ? <CaseTable rows={rows} /> : <Empty title="No case yet">Nobody had to look at this player so far.</Empty>}
    </Loaded>
  );
}

function VisitList({ player }: { player: string }) {
  const path = `/players/${player}/sessions`;
  const query = useInfiniteQuery({
    queryKey: keyOf(path),
    queryFn: ({ pageParam }) => read<Visits>(path + search({ before: pageParam })),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
  });
  if (query.isPending) {
    return <Waiting lines={6} />;
  }
  if (query.isError) {
    return <Failure error={query.error} retry={() => void query.refetch()} />;
  }
  const visits = query.data.pages.flatMap(({ sessions }) => sessions);
  if (!visits.length) {
    return <Empty title="No visits on record">Older visits are deleted after the time set in the Core.</Empty>;
  }
  return (
    <div className="stack gap-3">
      <Table label="Visits" head={[
        { key: "start", label: "Joined" }, { key: "length", label: "Stayed" }, { key: "servers", label: "Servers" }, { key: "client", label: "Client" },
        { key: "chat", label: "Chat", className: "num" }, { key: "commands", label: "Commands", className: "num" }, { key: "flags", label: "Flags", className: "num" }, { key: "reports", label: "Reports", className: "num" },
      ]}>
        {visits.map((visit) => (
          <tr key={visit.startedAt}>
            <td><When at={visit.startedAt} /></td>
            <td className="nowrap">{visit.endedAt ? span((Date.parse(visit.endedAt) - Date.parse(visit.startedAt)) / 1000) : <Online online label />}</td>
            <td>{visit.servers.join(", ")}{visit.via ? <span className="muted"> through {visit.via}</span> : null}</td>
            <td className="soft">{visit.brand ? clientName(visit.brand) : ""}</td>
            <td className="num">{visit.chat || ""}</td>
            <td className="num">{visit.commands || ""}</td>
            <td className={`num${visit.flags ? " tone-high strong" : ""}`}>{visit.flags || ""}</td>
            <td className={`num${visit.reports ? " tone-medium strong" : ""}`}>{visit.reports || ""}</td>
          </tr>
        ))}
      </Table>
      {query.hasNextPage ? <div><Button busy={query.isFetchingNextPage} onClick={() => void query.fetchNextPage()}>Show older visits</Button></div> : null}
    </div>
  );
}

const STRENGTH = { HIGH: "Very likely the same person", MEDIUM: "Likely connected", LOW: "Maybe connected" };

/** Both lists are only loaded on request: each look is written to the audit log with the name of whoever looked. */
function Accounts({ player }: { player: PlayerProfile }) {
  const { may } = useSession();
  const { recent } = useProof();
  const [links, setLinks] = useState(false);
  const linked = useCore<LinkedAccount[]>(`/players/${player.id}/links`, { enabled: links, fresh: 600 });
  const [addresses, setAddresses] = useState<Address[] | null>(null);
  const show = useAction(() => recent(`See the connections of ${player.name}`, () => read<Address[]>(`/players/${player.id}/addresses`)), { then: setAddresses });
  return (
    <div className="stack gap-6">
      {may("players.links") ? (
        <section className="stack gap-3">
          <h3>Linked accounts</h3>
          {links ? (
            <Loaded query={linked} lines={3}>
              {(list) => list.length ? (
                <Table label="Linked accounts" head={[{ key: "name", label: "Account" }, { key: "strength", label: "Link" }, { key: "state", label: "State" }, { key: "since", label: "Shared since" }, { key: "last", label: "Last shared", className: "num" }]}>
                  {list.map((one) => (
                    <Row key={one.account.id}>
                      <td><PlayerLink person={one.account} />{one.staffRole ? <span className="muted"> {one.staffRole}</span> : null}</td>
                      <td>{STRENGTH[one.strength]}</td>
                      <td><span className="line">{one.banned ? <Tag tone="critical">Banned</Tag> : null}{one.openCase ? <ButtonLink small tone="quiet" to={`/cases/${one.openCase}`}>Case #{one.openCase}</ButtonLink> : null}</span></td>
                      <td className="soft">{dateOnly(one.firstSeen)}</td>
                      <td className="num soft"><Ago at={one.lastSeen} /></td>
                    </Row>
                  ))}
                </Table>
              ) : <Empty title="No linked accounts">No other account used the same connection.</Empty>}
            </Loaded>
          ) : (
            <Note action={<Button small onClick={() => setLinks(true)}>Show accounts</Button>}>Accounts that used the same connection. Looking is kept in the <AuditLog of={player} />.</Note>
          )}
        </section>
      ) : null}
      {may("players.connections") ? (
        <section className="stack gap-3">
          <h3>Connections</h3>
          {addresses ? (addresses.length ? (
            <Table label="Connections" head={[{ key: "country", label: "Country" }, { key: "provider", label: "Provider" }, { key: "vpn", label: "VPN" }, { key: "used", label: "Visits", className: "num" }, { key: "shared", label: "Shared with", className: "num" }, { key: "last", label: "Last used", className: "num" }]}>
              {addresses.map((one) => (
                <tr key={one.hash}>
                  <td>{one.country ?? <span className="muted">Unknown</span>}</td>
                  <td>{one.provider ?? <span className="muted">Unknown</span>}{one.asn ? <span className="muted"> AS{one.asn}</span> : null}</td>
                  <td>{one.vpn === null ? <span className="muted">Not checked</span> : one.vpn ? <Tag tone="high">VPN or hosting</Tag> : "No"}</td>
                  <td className="num">{one.sessions}</td>
                  <td className="num">{one.sharedWith ? plural(one.sharedWith, "account") : "nobody"}</td>
                  <td className="num soft"><Ago at={one.lastSeen} /></td>
                </tr>
              ))}
            </Table>
          ) : <Empty title="No connections on record" />) : (
            <Note action={<Button small busy={show.isPending} onClick={() => show.mutate()}>Show connections</Button>}>
              Country, provider and VPN. Argos keeps no IP addresses. Needs a code and is kept in the <AuditLog of={player} />.
            </Note>
          )}
        </section>
      ) : null}
    </div>
  );
}

const AuditLog = ({ of }: { of: PlayerProfile }) => <Go to={`/manage/audit${search({ player: of.name })}`}>audit log</Go>;

function StaffActions({ player }: { player: PlayerProfile }) {
  const { may } = useSession();
  const path = `/players/${player.id}/staff-activity`;
  const query = useInfiniteQuery({
    queryKey: keyOf(path),
    queryFn: ({ pageParam }) => read<AuditPage>(path + search({ before: pageParam })),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
  });
  if (query.isPending) {
    return <Waiting lines={6} />;
  }
  if (query.isError) {
    return <Failure error={query.error} retry={() => void query.refetch()} />;
  }
  const entries = query.data.pages.flatMap((page) => page.entries);
  return (
    <div className="stack gap-3">
      <p className="muted">What staff did with this player{may("audit.view") ? ", and who looked at their record" : ""}.</p>
      {entries.length ? <AuditList entries={entries} about={player} /> : <Empty title="Nothing yet" />}
      {query.hasNextPage ? <div><Button busy={query.isFetchingNextPage} onClick={() => void query.fetchNextPage()}>Show older</Button></div> : null}
    </div>
  );
}
