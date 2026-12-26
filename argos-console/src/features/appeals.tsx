import { Check, LockKeyhole, LockKeyholeOpen, Mic, MicOff, X } from "lucide-react";
import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import type { Appeal, Appeals, AppealStatus } from "../core/contract";
import { search, send } from "../core/http";
import { useLeaving } from "../core/leaving";
import { useAction, useCore } from "../core/query";
import { useSession } from "../core/session";
import { Ago, Left, When } from "../core/time";
import { names, plural, punishmentWord } from "../core/words";
import { Button } from "../kit/button";
import { Fact, Facts, Page, Panel, Row, Table, Tag } from "../kit/data";
import { Field, Segments, TextArea } from "../kit/field";
import { Go, Linked, PlayerLink, PunishmentName, PunishmentState, Who } from "../kit/marks";
import { Modal } from "../kit/overlay";
import { Empty, Failure, Loaded, Note, Waiting } from "../kit/state";
import { punishmentPage } from "../shell/places";

type Status = AppealStatus | "ALL";
const STATUSES: { value: Status; label: string }[] = [
  { value: "OPEN", label: "Open" },
  { value: "ACCEPTED", label: "Accepted" },
  { value: "REJECTED", label: "Rejected" },
  { value: "ALL", label: "All" },
];
const EMPTY: Record<Status, [string, string]> = {
  OPEN: ["No appeal is waiting", "Banned players write one on the appeal page, muted ones in game."],
  ACCEPTED: ["No appeal was accepted yet", "Accepting one lifts the punishment."],
  REJECTED: ["No appeal was rejected yet", ""],
  ALL: ["No appeals yet", "Banned players write one on the appeal page, muted ones in game."],
};
const STATE: Record<AppealStatus, { label: string; tone: "high" | "good" | "critical" }> = {
  OPEN: { label: "Open", tone: "high" },
  ACCEPTED: { label: "Accepted", tone: "good" },
  REJECTED: { label: "Rejected", tone: "critical" },
};

/** The appeals that wait, or were answered. One opens in a dialog, and has an address of its own for links to it. */
export function AppealsPage() {
  const [params, setParams] = useSearchParams();
  const status = STATUSES.find(({ value }) => value === params.get("status"))?.value ?? "OPEN";
  const query = useCore<Appeals>(`/appeals${search({ status })}`, { every: 20, keep: true });
  const set = (name: string, value: string | null, replace = false) => setParams((before) => {
    const after = new URLSearchParams(before);
    if (value) {
      after.set(name, value);
    } else {
      after.delete(name);
    }
    return after;
  }, { replace, preventScrollReset: true });
  const picked = Number(params.get("appeal")) || null;
  const open = (id: number) => set("appeal", String(id));
  return (
    <Page title="Appeals" tab="Appeals">
      <div className="filters">
        <Segments label="Which appeals" value={status} options={STATUSES} onChange={(next) => set("status", next === "OPEN" ? null : next)} />
      </div>
      <Loaded query={query} lines={8}>
        {({ appeals, enabled }) => (
          <div className="stack gap-4">
            {enabled ? null : <Note tone="high">Appeals are switched off. Players cannot send new ones; set <code>argos.core.appeals.enabled</code> to take them.</Note>}
            <Panel flush>
              {appeals.length ? <AppealTable appeals={appeals} open={open} answered={status !== "OPEN"} /> : <Empty title={EMPTY[status][0]}>{EMPTY[status][1]}</Empty>}
            </Panel>
          </div>
        )}
      </Loaded>
      <AppealDialog id={picked} listed={query.data?.appeals.find(({ id }) => id === picked)} onClose={() => set("appeal", null, true)} />
    </Page>
  );
}

const HEAD = [
  { key: "player", label: "Player" },
  { key: "punishment", label: "Punishment" },
  { key: "text", label: "What they wrote" },
  { key: "state", label: "State" },
  { key: "sent", label: "Sent", className: "num" },
];

function AppealTable({ appeals, open, answered }: { appeals: Appeal[]; open: (id: number) => void; answered: boolean }) {
  return (
    <Table label="Appeals" head={answered ? HEAD : HEAD.filter(({ key }) => key !== "state")} className="table-pick">
      {appeals.map((appeal) => (
        <Row key={appeal.id} onClick={(event) => {
          if (!(event.target as Element).closest("a, button") && !window.getSelection()?.toString()) {
            // So the focus comes back to this row when the dialog closes.
            event.currentTarget.querySelector("button")?.focus({ preventScroll: true });
            open(appeal.id);
          }
        }}>
          <td><button type="button" className="name" translate="no" aria-label={`Appeal of ${appeal.player.name}`} onClick={() => open(appeal.id)}>{appeal.player.name}</button></td>
          <td>{appeal.punishment ? <PunishmentName type={appeal.punishment.type} /> : null}</td>
          <td className="soft appeal-cell"><span className="cut">{appeal.text}</span></td>
          {answered ? <td><Tag tone={STATE[appeal.status].tone}>{STATE[appeal.status].label}</Tag></td> : null}
          <td className="num soft"><Ago at={appeal.createdAt} /></td>
        </Row>
      ))}
    </Table>
  );
}

interface Draft {
  accept: boolean | null;
  reply: string;
  note: string;
  sent?: boolean;
}
const BLANK: Draft = { accept: null, reply: "", note: "" };
const LEAVING = { title: "Leave the appeals?", body: "The answer you started is not saved and will be lost.", action: "Leave page" };

/**
 * One appeal with everything needed to answer it: write to the player, choose what happens, confirm. What was filled in
 * stays when the dialog is closed, to look something up first.
 */
function AppealDialog({ id, listed, onClose }: { id: number | null; listed: Appeal | undefined; onClose: () => void }) {
  const { me, may } = useSession();
  // From a link it may be in none of the lists.
  const single = useCore<Appeal>(`/appeals/${id ?? 0}`, { enabled: id !== null && !listed });
  const current = id === null ? undefined : listed ?? single.data;
  const [last, setLast] = useState<Appeal>();
  if (current && current !== last) {
    setLast(current);
  }
  // Stays filled while the dialog closes, and when an answer took the appeal off the list.
  const appeal = current ?? (id === null || last?.id === id ? last : undefined);
  const [drafts, setDrafts] = useState<Record<number, Draft>>({});
  const [tried, setTried] = useState<number | null>(null);
  const draft = (appeal && drafts[appeal.id]) ?? BLANK;
  const write = (next: Partial<Draft>) => appeal && setDrafts((before) => ({ ...before, [appeal.id]: { ...draft, ...next } }));
  useLeaving(Object.values(drafts).some(({ reply, note, sent }) => !sent && Boolean(reply.trim() || note.trim())), LEAVING);

  const decide = useAction(({ to, accept }: { to: Appeal; accept: boolean }) =>
    send(`/appeals/${to.id}/decide`, { accept, reply: draft.reply.trim(), note: draft.note.trim() || null }), {
    done: (_, { to, accept }) => `${to.player.name}'s appeal is ${accept ? "accepted" : "rejected"}${accept && to.punishment?.active ? `, the ${punishmentWord(to.punishment.type)} is lifted` : ""}`,
    refresh: ["/appeals", "/punishments", "/players", "/cases", "/dashboard", "/inbox"],
    then: (_, { to }) => {
      // Not emptied, because the dialog still shows it while it closes.
      setDrafts((before) => ({ ...before, [to.id]: { ...(before[to.id] ?? BLANK), sent: true } }));
      onClose();
    },
  });
  const punishment = appeal?.punishment;
  const what = punishment ? punishmentWord(punishment.type) : "punishment";
  const own = punishment?.issuedBy?.id === me.id && !me.rules.answerOwnAppeals;
  const answering = appeal?.status === "OPEN" && may("appeals.decide") && !own;
  const lifts = !punishment || punishment.active;
  // Accepting revokes the punishment, also one that is over, so it needs the right to do that.
  const mayAccept = !punishment || punishment.revokedAt !== null || punishment.mayRevoke;
  const ruling = draft.accept && !mayAccept ? null : draft.accept;
  // The icons show what becomes of the punishment, not of the appeal.
  const [lifted, stays] = !lifts ? [Check, X] : punishment?.type === "MUTE" ? [Mic, MicOff] : [LockKeyholeOpen, LockKeyhole];
  const options = [
    {
      accept: true, icon: lifted, label: lifts ? `Accept and lift ${what}` : "Accept", off: !mayAccept,
      hint: !mayAccept ? `Your role cannot revoke this ${what}. Someone who can has to accept the appeal.` : lifts ? `The ${what} ends at once.` : `The ${what} is over already.`,
    },
    { accept: false, icon: stays, label: "Reject", off: false, hint: lifts ? `The ${what} stays in force.` : "Nothing else changes." },
  ];
  const checking = tried === appeal?.id;
  const submit = () => {
    if (!appeal || !answering) {
      return;
    }
    setTried(appeal.id);
    if (ruling !== null && draft.reply.trim()) {
      decide.mutate({ to: appeal, accept: ruling });
    }
  };

  return (
    <Modal wide open={id !== null} onClose={onClose} onSubmit={submit}
      title={appeal ? <>Appeal of <PlayerLink person={appeal.player} /></> : "Appeal"}
      description={appeal ? <>Sent {appeal.source === "WEB" ? "on the appeal page" : "in game"} <When at={appeal.createdAt} /></> : null}
      footer={answering ? (
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" tone="primary" busy={decide.isPending}>
            {ruling === null ? "Confirm" : ruling ? options[0]?.label : "Reject appeal"}
          </Button>
        </>
      ) : null}>
      {appeal ? (
        <>
          <p className="prose appeal-text">{appeal.text}</p>
          {punishment ? (
            <section className="stack gap-2">
              <h3 className="row"><PunishmentName type={punishment.type} /> <Go to={punishmentPage(punishment.id)} className="muted">#{punishment.id}</Go></h3>
              <Facts>
                <Fact label="State"><PunishmentState punishment={punishment} /></Fact>
                <Fact label="For">{names(punishment.reasons, 6) || <span className="muted">No reason from the catalogue</span>}</Fact>
                <Fact label="Why">{punishment.justification ? <Linked text={punishment.justification} /> : <span className="muted">Nothing written</span>}</Fact>
                <Fact label="Issued by"><Who person={punishment.issuedBy} />, <When at={punishment.startsAt} /></Fact>
                {punishment.endsAt ? <Fact label="Until"><When at={punishment.endsAt} /> <span className="muted">(<Left until={punishment.endsAt} />)</span></Fact> : null}
                {punishment.caseId ? <Fact label="Case"><Link to={`/cases/${punishment.caseId}`}>#{punishment.caseId}</Link></Fact> : null}
              </Facts>
            </section>
          ) : null}
          {answering ? (
            <>
              <Field label={`Answer to ${appeal.player.name}`} aside={draft.reply.length > 800 ? `${plural(1000 - draft.reply.length, "character")} left` : undefined}
                error={checking && !draft.reply.trim() ? "Write the player an answer first" : null}>
                <TextArea value={draft.reply} onChange={(reply) => write({ reply })} rows={4} maxLength={1000} />
              </Field>
              <Field label="Internal note" aside="optional" hint="Only staff read this.">
                <TextArea value={draft.note} onChange={(note) => write({ note })} rows={2} maxLength={1000} />
              </Field>
              <div className="stack gap-2">
                <fieldset className="rulings" data-invalid={(checking && ruling === null) || undefined}>
                  <legend className="sr-only">Decision</legend>
                  {options.map(({ accept, icon: Icon, label, hint, off }) => (
                    <label key={label} className={`ruling ruling-${accept ? "good" : "critical"}`} data-on={ruling === accept || undefined} data-off={off || undefined}>
                      <input type="radio" name="decision" className="sr-only" checked={ruling === accept} disabled={off} onChange={() => write({ accept })} />
                      <span className="ruling-icon" aria-hidden><Icon size={22} /></span>
                      <span className="grow"><span className="strong">{label}</span><span className="small muted verdict-hint">{hint}</span></span>
                      <span className="verdict-dot" aria-hidden />
                    </label>
                  ))}
                </fieldset>
                {checking && ruling === null ? <p className="field-error" role="alert">Choose what happens first</p> : null}
              </div>
            </>
          ) : appeal.status === "OPEN" ? (
            <Note>{own ? `You gave this ${what} yourself, so someone else answers the appeal.` : "Your role cannot answer appeals."}</Note>
          ) : <Answered appeal={appeal} />}
        </>
      ) : single.isError ? <Failure error={single.error} /> : <Waiting lines={6} />}
    </Modal>
  );
}

function Answered({ appeal }: { appeal: Appeal }) {
  const { status, decidedBy, decidedAt, reply, note } = appeal;
  return (
    <section className="stack gap-2">
      <h3 className="row"><Tag tone={STATE[status].tone}>{STATE[status].label}</Tag>
        <span className="muted"><Who person={decidedBy} />{decidedAt ? <>, <When at={decidedAt} /></> : null}</span></h3>
      {reply ? <blockquote className="quote">{reply}</blockquote> : null}
      {note ? <p className="soft"><span className="strong">Internal note:</span> <Linked text={note} /></p> : null}
    </section>
  );
}
