import { FolderPlus } from "lucide-react";
import { useMemo, useState } from "react";
import { useNavigate, useSearchParams } from "react-router";
import type { CheckStats, UnreviewedPlayer } from "../core/contract";
import { send } from "../core/http";
import { useAction, useCore } from "../core/query";
import { useSession } from "../core/session";
import { Ago } from "../core/time";
import { CHECK_VERDICT, plural } from "../core/words";
import { Button, Tip } from "../kit/button";
import { Fact, Facts, Page, Panel, Row, Table, Tag } from "../kit/data";
import { SearchInput, Segments } from "../kit/field";
import { Online, PlayerLink } from "../kit/marks";
import { m } from "../kit/motion";
import { Sheet } from "../kit/overlay";
import { Empty, Loaded } from "../kit/state";

type View = "all" | "live" | "silent";

/** How far each anticheat check can be trusted, measured by what staff decided about the players it flagged. */
export function Checks() {
  const query = useCore<CheckStats[]>("/checks", { every: 60 });
  const [view, setView] = useState<View>("all");
  // In the address, so that the name of a check can lead here from anywhere.
  const [params, setParams] = useSearchParams();
  const text = params.get("q") ?? "";
  const [open, setOpen] = useState<string | null>(null);
  const [last, setLast] = useState<string | null>(null);
  const key = (check: CheckStats) => `${check.source}/${check.check}`;
  const shown = useMemo(() => query.data?.filter((check) =>
    (view === "all" || check.silent === (view === "silent")) && `${check.source} ${check.check}`.toLowerCase().includes(text.trim().toLowerCase())) ?? [], [query.data, view, text]);
  const picked = query.data?.find((check) => key(check) === (open ?? last));
  return (
    <Page title="Anticheat checks" tab="Anticheat checks"
      about="How often each check was right in the last 30 days, judged by the verdicts on the players it flagged.">
      <div className="filters">
        <Segments label="Which checks" value={view} onChange={setView} options={[
          { value: "all", label: "All" }, { value: "live", label: "Live" }, { value: "silent", label: "Silent" },
        ]} />
        <SearchInput label="Find a check" value={text} onChange={(next) => setParams(next ? { q: next } : {}, { replace: true, preventScrollReset: true })} />
      </div>
      <Panel flush>
        <Loaded query={query} lines={10}>
          {(all) => shown.length ? (
            <Table label="Checks" className="table-pick" head={[
              { key: "name", label: "Check" }, { key: "state", label: "Mode" }, { key: "flags", label: "Flags", className: "num" }, { key: "players", label: "Players", className: "num" },
              { key: "verdicts", label: "Verdicts" }, { key: "alarm", label: "False alarms", className: "num" }, { key: "judge", label: "Assessment" }, { key: "open", label: "Not reviewed", className: "num" }, { key: "last", label: "Last", className: "num" },
            ]}>
              {shown.map((check) => {
                const judged = CHECK_VERDICT[check.verdict];
                const show = () => { setOpen(key(check)); setLast(key(check)); };
                return (
                  <Row key={key(check)} onClick={(event) => { if (!(event.target as Element).closest("a, button")) { show(); } }}>
                    <td><button type="button" className="name" onClick={show}>{check.check}</button> <span className="muted">{check.source}</span></td>
                    <td className="soft">{check.silent ? "Silent" : "Live"}</td>
                    <td className="num">{check.flags.toLocaleString("en")}</td>
                    <td className="num">{check.players}</td>
                    <td><Verdicts check={check} /></td>
                    <td className="num">{check.falseAlarmRate === null ? <span className="muted">unknown</span> : percent(check.falseAlarmRate)}</td>
                    <td><Tag tone={judged.tone}>{judged.label}</Tag></td>
                    <td className="num">{check.unreviewed || <span className="muted">0</span>}</td>
                    <td className="num soft">{check.lastAt ? <Ago at={check.lastAt} /> : "never"}</td>
                  </Row>
                );
              })}
            </Table>
          ) : <Empty title={all.length ? "No check matches" : "No checks yet"}>{all.length ? null : "Checks show up here with their first flag from Grim, Vulcan or another anticheat."}</Empty>}
        </Loaded>
      </Panel>
      <Sheet open={open !== null && picked !== undefined} onClose={() => setOpen(null)} title={picked?.check ?? ""} description={picked ? `${picked.source}, ${picked.silent ? "silent" : "live"}` : null}>
        {picked ? <Details key={key(picked)} check={picked} /> : null}
      </Sheet>
    </Page>
  );
}

const percent = (share: number) => `${Math.round(share * 100)}%`;

/** Shares of the verdicts as one bar; the numbers come with the tooltip and stand in the details. */
function Verdicts({ check, wide }: { check: CheckStats; wide?: boolean }) {
  const parts = [
    { key: "right", count: check.justified, label: "justified" },
    { key: "wrong", count: check.unjustified, label: "unjustified" },
    { key: "unclear", count: check.unclear, label: "unclear" },
    { key: "other", count: check.otherReasons, label: "punished for something else" },
  ].filter(({ count }) => count > 0);
  if (!parts.length) {
    return <span className="muted">None yet</span>;
  }
  const label = parts.map(({ count, label: name }) => `${count} ${name}`).join(", ");
  return (
    <Tip text={label}>
      <span className={`shares${wide ? " shares-wide" : ""}`} role="img" aria-label={label}>
        {parts.map(({ key, count }) => <m.span key={key} className={`share share-${key}`} initial={{ flexGrow: 0 }} animate={{ flexGrow: count }} transition={{ duration: 0.4, ease: [0.2, 0.8, 0.2, 1] }} />)}
      </span>
    </Tip>
  );
}

function Details({ check }: { check: CheckStats }) {
  const { may } = useSession();
  const navigate = useNavigate();
  const players = useCore<UnreviewedPlayer[]>(`/checks/${encodeURIComponent(check.source)}/${encodeURIComponent(check.check)}/unreviewed`);
  const open = useAction((id: string) => send<{ id: number }>(`/players/${id}/cases`), {
    done: ({ id }) => `Case #${id} opened`, refresh: ["/cases", "/dashboard", "/checks"], then: ({ id }) => void navigate(`/cases/${id}`),
  });
  const judged = CHECK_VERDICT[check.verdict];
  return (
    <>
      <div className="stack gap-2">
        <div><Tag tone={judged.tone}>{judged.label}</Tag></div>
        <p className="soft">{judged.hint}</p>
      </div>
      <Verdicts check={check} wide />
      <Facts>
        <Fact label="Justified">{check.justified}</Fact>
        <Fact label="Unjustified">{check.unjustified}</Fact>
        <Fact label="Unclear">{check.unclear}</Fact>
        <Fact label="Other reasons">{check.otherReasons}</Fact>
        <Fact label="False alarms">{check.falseAlarmRate === null ? `Known after ${plural(check.minDecided, "decided player")}` : `${percent(check.falseAlarmRate)}, at most ${percent(check.maxFalseAlarmRate)} is fine`}</Fact>
      </Facts>
      <section className="stack gap-2">
        <h3>Flagged, but not reviewed</h3>
        <Loaded query={players} lines={3} compact>
          {(list) => list.length ? (
            <ul className="pick-list">
              {list.map((one) => (
                <li key={one.player.id} className="row pick-row">
                  <span className="grow"><PlayerLink person={one.player} /> <Online online={one.online} />
                    <span className="small muted pick-detail">{plural(one.flags, "flag")}, last <Ago at={one.lastAt} /></span></span>
                  {may("cases.take") ? <Button small icon={FolderPlus} busy={open.isPending && open.variables === one.player.id} disabled={open.isPending} onClick={() => open.mutate(one.player.id)}>Open a case</Button> : null}
                </li>
              ))}
            </ul>
          ) : <p className="muted">Every flagged player has been looked at.</p>}
        </Loaded>
      </section>
    </>
  );
}
