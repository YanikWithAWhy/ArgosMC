import { Bell, BellOff, CirclePause, CirclePlay, EllipsisVertical, Gavel, Hand, UserRound, UserRoundPlus, Undo2 } from "lucide-react";
import { useMemo, useState } from "react";
import { useParams } from "react-router";
import type { Assignee, CaseDetail, Evidence as EvidenceItem, RecordingSummary } from "../../core/contract";
import { change, isCoreError, remove, search, send } from "../../core/http";
import { useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { Ago, Left, localInput } from "../../core/time";
import { ORIGIN, plural } from "../../core/words";
import { Button, IconButton } from "../../kit/button";
import { Page, Panel } from "../../kit/data";
import { Field, SearchInput, TextInput } from "../../kit/field";
import { CaseState, Linked, Online, PlayerLink, PriorityMark, Who } from "../../kit/marks";
import { Reveal } from "../../kit/motion";
import { Menu, MenuItem, Modal } from "../../kit/overlay";
import { Empty, Failure, Loaded, Note, Waiting } from "../../kit/state";
import { Tabs } from "../../kit/tabs";
import { Activity } from "../players/activity";
import { Recordings } from "../players/recordings";
import { PunishmentList } from "../punishments";
import { Decide, Decision } from "./decision";
import { Evidence } from "./evidence";
import { History } from "./history";
import { Notes } from "./notes";
import { PlayerFacts, ScoreFacts } from "./side";
import { ReportsAndFlags } from "./signals";

export function Case() {
  const id = Number(useParams().id);
  const detail = useCore<CaseDetail>(`/cases/${id}`, { every: 10, enabled: Number.isInteger(id) && id > 0 });
  if (detail.data) {
    return <Room key={id} detail={detail.data} />;
  }
  return (
    <Page title={`Case #${Number.isNaN(id) ? "?" : id}`} tab="Case">
      {isCoreError(detail.error, "not_found") || !(id > 0)
        ? <Empty title="There is no such case">Check the number, or look for the player instead.</Empty>
        : detail.isError ? <Failure error={detail.error} retry={() => void detail.refetch()} /> : <Waiting lines={9} />}
    </Page>
  );
}

type View = "signals" | "activity" | "evidence" | "recordings" | "notes" | "record" | "history";
const DAY = 86_400_000;

/** Everything about one case on one page: what speaks for and against it on the left, what to do about it on the right. */
function Room({ detail }: { detail: CaseDetail }) {
  const { summary: row, player } = detail;
  const { may } = useSession();
  const [view, setView] = useState<View>("signals");
  const about = useMemo(() => ({
    id: row.id,
    from: Date.parse(row.openedAt) - 2 * DAY,
    to: row.decidedAt ? Date.parse(row.decidedAt) + DAY / 4 : null,
  }), [row.id, row.openedAt, row.decidedAt]);
  const evidence = useCore<EvidenceItem[]>(`/cases/${row.id}/evidence`);
  const recordings = useCore<RecordingSummary[]>(
    `/players/${player.id}/blackbox${search({ from: new Date(Date.parse(row.openedAt) - 14 * DAY).toISOString() })}`, { every: 60 });
  return (
    <Page
      tab={`#${row.id} ${row.player.name}`}
      title={<><span className="muted">#{row.id}</span> <PlayerLink person={row.player} /></>}
      about={(
        <span className="line gap-4">
          <PriorityMark priority={row.priority} />
          <CaseState row={row} />
          <span>{ORIGIN[row.origin]}, opened <Ago at={row.openedAt} /></span>
          <span>{row.assignee ? <>Handled by <Who person={row.assignee} /></> : row.status === "CLOSED" ? null : "Nobody handles it"}</span>
          <Online online={player.online} label />
        </span>
      )}
      actions={<Moves detail={detail} />}
    >
      <Reveal show={row.status === "WAITING"}>
        <Note icon={CirclePause}>
          <span className="strong">On hold.</span> <Linked text={row.waitingFor ?? ""} />{row.waitingUntil ? <> (<Left until={row.waitingUntil} over="time is up" />)</> : null}
        </Note>
      </Reveal>
      <div className="case">
        <div>
          <Panel>
            <Tabs<View> label="About this case" value={view} onChange={setView} tabs={[
              { value: "signals", label: "Signals", count: detail.reports.length + detail.flags.length },
              { value: "activity", label: "Activity" },
              { value: "evidence", label: "Evidence", count: evidence.data?.length },
              { value: "recordings", label: "Black box", count: recordings.data?.length },
              { value: "notes", label: "Notes", count: detail.notes.length },
              { value: "record", label: "Punishments", count: player.counts.punishments },
              { value: "history", label: "History" },
            ]}>
              {view === "signals" ? <ReportsAndFlags reports={detail.reports} flags={detail.flags} securityBan={row.securityBan} />
                : view === "activity" ? <Activity player={player} about={about} />
                  : view === "evidence" ? <Evidence caseId={row.id} open={row.status !== "CLOSED"} query={evidence} />
                    : view === "recordings" ? <Recordings query={recordings} />
                      : view === "notes" ? <Notes notes={detail.notes} path={`/cases/${row.id}/notes`} refresh={[`/cases/${row.id}`]} />
                        : view === "record" ? <PunishmentList player={player.id} />
                          : <History events={detail.events} assignee={row.assignee} />}
            </Tabs>
          </Panel>
        </div>
        <div className="case-side">
          <Decision detail={detail} />
          <ScoreFacts row={row} mayExplain={may("score.breakdown")} />
          <PlayerFacts player={player} />
        </div>
      </div>
    </Page>
  );
}

/** What can be done with the case besides deciding it. The Core says which of these this person may do. */
function Moves({ detail }: { detail: CaseDetail }) {
  const { summary: row, actions, following } = detail;
  const { me } = useSession();
  const [asking, setAsking] = useState<"decide" | "assign" | "hold" | null>(null);
  const path = `/cases/${row.id}`;
  const refresh = ["/cases", "/dashboard", "/inbox"];
  const take = useAction(() => send(`${path}/assign`, { assignee: me.id }), { done: `Case #${row.id} is yours`, refresh });
  const giveBack = useAction(() => send(`${path}/assign`, { assignee: null }), { done: "Case given back", refresh });
  const resume = useAction(() => send(`${path}/resume`), { done: "Case goes on", refresh });
  const follow = useAction(() => following ? remove(`${path}/follow`) : change(`${path}/follow`), {
    done: () => following ? "You no longer follow this case" : "You will hear about this case", refresh: [path, "/inbox"],
  });
  const waiting = row.status === "WAITING";
  return (
    <>
      {actions.decide ? <Button tone="primary" icon={Gavel} onClick={() => setAsking("decide")}>Decide</Button> : null}
      {actions.take ? <Button tone={actions.decide ? undefined : "primary"} icon={Hand} busy={take.isPending} onClick={() => take.mutate()}>Take case</Button> : null}
      {actions.takeOver ? <Button icon={Hand} busy={take.isPending} onClick={() => take.mutate()}>Take over from {row.assignee?.name}</Button> : null}
      {actions.hold ? (
        waiting
          ? <Button icon={CirclePlay} busy={resume.isPending} onClick={() => resume.mutate()}>Go on</Button>
          : <Button icon={CirclePause} onClick={() => setAsking("hold")}>Put on hold</Button>
      ) : null}
      <IconButton label={following ? "Stop following this case" : "Follow this case"} icon={following ? BellOff : Bell}
        aria-pressed={following} busy={follow.isPending} onClick={() => follow.mutate()} />
      <Menu trigger={<button type="button" className="icon-btn" aria-label="More actions"><EllipsisVertical size={17} aria-hidden /></button>}>
        <MenuItem icon={UserRound} to={`/players/${row.player.id}`}>Open player</MenuItem>
        {actions.assign ? <MenuItem icon={UserRoundPlus} onSelect={() => setAsking("assign")}>Hand to someone else</MenuItem> : null}
        {actions.giveBack ? <MenuItem icon={Undo2} onSelect={() => giveBack.mutate()}>Give back to the queue</MenuItem> : null}
      </Menu>
      {actions.decide ? <Decide detail={detail} open={asking === "decide"} onClose={() => setAsking(null)} /> : null}
      <Assign open={asking === "assign"} detail={detail} onClose={() => setAsking(null)} />
      <Hold open={asking === "hold"} id={row.id} onClose={() => setAsking(null)} />
    </>
  );
}

function Assign({ open, detail, onClose }: { open: boolean; detail: CaseDetail; onClose: () => void }) {
  const { summary: row } = detail;
  const [text, setText] = useState("");
  const people = useCore<Assignee[]>(`/cases/${row.id}/assignees`, { enabled: open });
  const assign = useAction((to: Assignee) => send(`/cases/${row.id}/assign`, { assignee: to.id }), {
    done: (_, to) => `Case handed to ${to.name}`, refresh: ["/cases", "/dashboard"], then: onClose,
  });
  return (
    <Modal open={open} onClose={onClose} title={`Hand case #${row.id} to someone`} description="They get a message about it.">
      <Loaded query={people} lines={4}>
        {(all) => {
          const others = all.filter(({ id, name }) => id !== row.assignee?.id && name.toLowerCase().includes(text.trim().toLowerCase()));
          return (
            <div className="stack gap-3">
              {all.length > 8 ? <SearchInput label="Find staff" value={text} onChange={setText} delay={0} /> : null}
              {others.length ? (
                <ul className="pick-list">
                  {others.map((one) => (
                    <li key={one.id}>
                      <button type="button" className="pick" disabled={assign.isPending} onClick={() => assign.mutate(one)}>
                        <span className="grow"><span className="strong">{one.name}</span> <span className="muted">{one.role}</span></span>
                        <Online online={one.online} />
                        <span className="muted small">{plural(one.openCases, "open case")}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              ) : <Empty title="Nobody to hand it to">Only staff who take cases, and whom your role may hand cases to, are listed.</Empty>}
            </div>
          );
        }}
      </Loaded>
    </Modal>
  );
}

function Hold({ open, id, onClose }: { open: boolean; id: number; onClose: () => void }) {
  const [reason, setReason] = useState("");
  const [until, setUntil] = useState(() => localInput(new Date(Date.now() + DAY)));
  const [tried, setTried] = useState(false);
  const hold = useAction(() => send(`/cases/${id}/waiting`, { waitingFor: reason.trim(), until: until ? new Date(until).toISOString() : null }), {
    done: "Case is on hold", refresh: ["/cases", "/dashboard"], then: () => { setReason(""); setTried(false); onClose(); },
  });
  return (
    <Modal open={open} onClose={onClose} title="Put this case on hold" description="It comes back to the queue by itself when the time is up."
      onSubmit={() => { setTried(true); if (reason.trim() && until) { hold.mutate(); } }}
      footer={<><Button onClick={onClose}>Cancel</Button><Button type="submit" tone="primary" busy={hold.isPending}>Put on hold</Button></>}>
      <Field label="What are you waiting for?" error={tried && !reason.trim() ? "Say what you are waiting for" : null}>
        <TextInput value={reason} onChange={setReason} maxLength={200} placeholder="Player is back online tonight" autoFocus />
      </Field>
      <Field label="Until" hint="At most 14 days from now." error={tried && !until ? "Choose a time" : null}>
        <TextInput type="datetime-local" value={until} onChange={setUntil} min={localInput(new Date())} max={localInput(new Date(Date.now() + 14 * DAY))} />
      </Field>
    </Modal>
  );
}

