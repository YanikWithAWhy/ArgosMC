import { Undo2 } from "lucide-react";
import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import type { Page as PageOf, PunishmentRow, PunishmentType } from "../core/contract";
import { search, send } from "../core/http";
import { useAction, useCore } from "../core/query";
import { Left, When, moment } from "../core/time";
import { PUNISHMENT, PUNISHMENT_SOURCE, names, punishmentWord } from "../core/words";
import { useAsk } from "../kit/ask";
import { Button } from "../kit/button";
import { Fact, Facts, Page, Pager, Panel, Row, Table } from "../kit/data";
import { Choice, SearchInput, Segments } from "../kit/field";
import { Linked, PlayerLink, PunishmentName, PunishmentState, Who } from "../kit/marks";
import { Sheet } from "../kit/overlay";
import { Empty, Loaded } from "../kit/state";

type Filter = "active" | "revoked" | "all";
const FILTERS: { value: Filter; label: string }[] = [
  { value: "active", label: "In force" },
  { value: "revoked", label: "Revoked" },
  { value: "all", label: "All" },
];
const TYPES = Object.keys(PUNISHMENT) as PunishmentType[];

export function Punishments() {
  const [params, setParams] = useSearchParams();
  const filter = FILTERS.find(({ value }) => value === params.get("filter"))?.value ?? "active";
  const type = TYPES.find((one) => one === params.get("type")) ?? null;
  const q = params.get("q") ?? "";
  const page = Math.max(0, Number(params.get("page")) || 0);
  const query = useCore<PageOf<PunishmentRow>>(`/punishments${search({ filter, type, q, page })}`, { every: 30, keep: true });
  const set = (next: Record<string, string | null>, replace = true) => setParams((before) => {
    const after = new URLSearchParams(before);
    after.delete("page");
    for (const [name, value] of Object.entries(next)) {
      if (value) {
        after.set(name, value);
      } else {
        after.delete(name);
      }
    }
    return after;
  }, { replace, preventScrollReset: true });
  return (
    <Page title="Punishments" tab="Punishments">
      <div className="filters">
        <Segments label="Which punishments" value={filter} onChange={(next) => set({ filter: next === "active" ? null : next }, false)} options={FILTERS} />
        <SearchInput label="Search punishments" placeholder="Player or ban ID" value={q} onChange={(next) => set({ q: next || null })} />
        <Choice<PunishmentType | "any"> label="Type" prefix="Type" value={type ?? "any"} onChange={(next) => set({ type: next === "any" ? null : next })}
          options={[{ value: "any", label: "Any" }, ...TYPES.map((one) => ({ value: one, label: PUNISHMENT[one] }))]} />
      </div>
      <Panel flush>
        <Loaded query={query} lines={10}>
          {(data) => data.items.length ? (
            <>
              <PunishmentTable rows={data.items} />
              <Pager page={data.page} pageSize={data.pageSize} total={data.total} what="punishments" onPage={(next) => set({ page: next ? String(next) : null }, false)} />
            </>
          ) : (
            <Empty title={q || type ? "No punishment matches" : filter === "active" ? "Nobody is punished right now" : "Nothing here yet"}
              action={q || type ? <Button onClick={() => set({ q: null, type: null })}>Clear filters</Button> : null}>
              {q || type ? "Look in all punishments, or search for another name." : "Punishments come from verdicts, Panoptes and staff in game."}
            </Empty>
          )}
        </Loaded>
      </Panel>
    </Page>
  );
}

/** All punishments of one player. */
export function PunishmentList({ player }: { player: string }) {
  const query = useCore<PunishmentRow[]>(`/players/${player}/punishments`);
  return (
    <Loaded query={query} lines={4}>
      {(rows) => rows.length ? <PunishmentTable rows={rows} single /> : <Empty title="Never punished">There is nothing on record for this player.</Empty>}
    </Loaded>
  );
}

const HEAD = [
  { key: "id", label: "Ban ID" },
  { key: "player", label: "Player" },
  { key: "type", label: "Type" },
  { key: "reasons", label: "For" },
  { key: "state", label: "State" },
  { key: "by", label: "By" },
  { key: "start", label: "Since", className: "num" },
];

function PunishmentTable({ rows, single }: { rows: PunishmentRow[]; single?: boolean }) {
  const [open, setOpen] = useState<number | null>(null);
  const [last, setLast] = useState<number | null>(null);
  const shown = rows.find(({ id }) => id === (open ?? last));
  const pick = (id: number) => {
    setOpen(id);
    setLast(id);
  };
  return (
    <>
      <Table label="Punishments" head={single ? HEAD.filter(({ key }) => key !== "player") : HEAD} className="table-pick">
        {rows.map((row) => (
          <Row key={row.id} data-off={!row.active || undefined} onClick={(event) => {
            if (!(event.target as Element).closest("a, button") && !window.getSelection()?.toString()) {
              pick(row.id);
            }
          }}>
            <td><button type="button" className="name" onClick={() => pick(row.id)} aria-label={`Details of punishment ${row.id}`}>#{row.id}</button></td>
            {single ? null : <td><PlayerLink person={row.player} /></td>}
            <td><PunishmentName type={row.type} /></td>
            <td className="soft reason-cell"><span className="cut">{row.reasons.length ? names(row.reasons) : row.justification}</span></td>
            <td><PunishmentState punishment={row} /></td>
            <td><Who person={row.issuedBy} /></td>
            <td className="num soft"><When at={row.startsAt} /></td>
          </Row>
        ))}
      </Table>
      <Sheet open={open !== null && shown !== undefined} onClose={() => setOpen(null)} title={shown ? `Ban ID ${shown.id}` : ""}
        description={shown ? <PunishmentName type={shown.type} /> : null}>
        {shown ? <Details row={shown} /> : null}
      </Sheet>
    </>
  );
}

function Details({ row }: { row: PunishmentRow }) {
  const ask = useAsk();
  const revoke = useAction(async () => {
    const reason = await ask({
      title: `Revoke this ${punishmentWord(row.type)}?`, body: `${row.player.name} is free of it at once.`, action: "Revoke punishment", danger: true,
      reason: { label: "Why?", hint: "Kept with the punishment. Only staff read it.", required: true, max: 500 },
    });
    return send(`/punishments/${row.id}/revoke`, { reason });
  }, { done: "Punishment revoked", refresh: ["/punishments", "/players", "/cases", "/dashboard", "/appeals"] });
  return (
    <>
      <Facts>
        <Fact label="Player"><PlayerLink person={row.player} /></Fact>
        <Fact label="For">{row.reasons.length ? row.reasons.join(", ") : <span className="muted">No reason from the catalogue</span>}</Fact>
        <Fact label="State"><PunishmentState punishment={row} /></Fact>
        <Fact label="Since"><When at={row.startsAt} /></Fact>
        <Fact label="Until">{row.endsAt ? <><When at={row.endsAt} />{row.active ? <span className="muted"> (<Left until={row.endsAt} />)</span> : null}</> : row.type === "WARN" || row.type === "KICK" ? "Took effect once" : "Permanent"}</Fact>
        <Fact label="Issued by"><Who person={row.issuedBy} />{row.issuerRole ? <span className="muted">, {row.issuerRole}</span> : null}</Fact>
        <Fact label="Through">{PUNISHMENT_SOURCE[row.source]}</Fact>
        {row.caseId ? <Fact label="Case"><Link to={`/cases/${row.caseId}`}>#{row.caseId}</Link></Fact> : null}
      </Facts>
      {row.justification ? <section className="stack gap-1"><h3>Why</h3><p className="prose"><Linked text={row.justification} /></p></section> : null}
      {row.revokedAt ? (
        <section className="stack gap-1">
          <h3>Revoked</h3>
          <p className="muted"><Who person={row.revokedBy} />, {moment(row.revokedAt)}</p>
          {row.revokeReason ? <p className="prose"><Linked text={row.revokeReason} /></p> : null}
        </section>
      ) : null}
      {row.mayRevoke ? <div><Button icon={Undo2} busy={revoke.isPending} onClick={() => revoke.mutate()}>Revoke punishment</Button></div> : null}
    </>
  );
}
