import { Ban, CalendarClock, Check, Hourglass, MicOff, PencilLine, TriangleAlert, Waves } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import type { CaseDetail, Level, PlannedPunishment, Reason, Resolution } from "../../core/contract";
import { remove, send } from "../../core/http";
import { useLeaving } from "../../core/leaving";
import { useAction, useCore } from "../../core/query";
import { useProof } from "../../core/proof";
import { useSession } from "../../core/session";
import { Ago, Left, When, isoSeconds, punishmentLength } from "../../core/time";
import { RESOLUTION, levelText, names, planned, plural } from "../../core/words";
import { useAsk } from "../../kit/ask";
import { Button } from "../../kit/button";
import { Panel } from "../../kit/data";
import { Field, TextArea, Tick } from "../../kit/field";
import { Go, Linked, PlayerLink, PunishmentName, PunishmentState, Who } from "../../kit/marks";
import { AnimatePresence, Reveal, Swap, arrive, m } from "../../kit/motion";
import { Modal } from "../../kit/overlay";
import { Failure, Note, Waiting } from "../../kit/state";
import { punishmentPage } from "../../shell/places";
import { Rules } from "./rules";
import { useWaiting } from "./wave";

const RESOLUTIONS: Resolution[] = ["JUSTIFIED", "UNJUSTIFIED", "UNCLEAR"];

/** What was decided and what still has to happen with it. Until then there is nothing to show; deciding is a dialog. */
export function Decision({ detail }: { detail: CaseDetail }) {
  const { summary: row, approval, wave } = detail;
  const kind = row.status === "CLOSED" ? "closed" : approval ? "approval" : wave ? "wave" : null;
  return (
    <AnimatePresence initial={false} mode="wait">
      {kind ? (
        <m.div key={kind} initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }} transition={arrive}>
          <Panel title={kind === "closed" ? "Verdict" : kind === "approval" ? "Second approval" : "Waits for the ban wave"}>
            {kind === "closed" ? <Closed detail={detail} />
              : approval ? <Approve detail={detail} approval={approval} />
                : wave ? <Queued detail={detail} wave={wave} /> : null}
          </Panel>
        </m.div>
      ) : null}
    </AnimatePresence>
  );
}

function Outcome({ punishments, ipBan }: { punishments: PlannedPunishment[]; ipBan?: boolean }) {
  return (
    <ul className="outcome">
      {punishments.map((one, index) => (
        <li key={index}>
          <span className="strong">{planned(one)}{ipBan && one.kind === "BAN" ? ", also by IP" : ""}</span>
          <span className="muted">{names(one.reasons, 4)}{Math.max(0, ...one.offences) > 1 ? `, offence ${Math.max(...one.offences)}` : ""}</span>
        </li>
      ))}
    </ul>
  );
}

const LEAVING = { title: "Leave this case?", body: "The verdict you started is not saved and will be lost.", action: "Leave case" };

/** Decides the case. What was filled in stays when the dialog is closed, so the evidence can be checked once more. */
export function Decide({ detail, open, onClose }: { detail: CaseDetail; open: boolean; onClose: () => void }) {
  const { summary: row, nextBanWave, reports, flags } = detail;
  const { may } = useSession();
  const [resolution, setResolution] = useState<Resolution | null>(null);
  const [codes, setCodes] = useState<ReadonlySet<string>>(new Set());
  const [justification, setJustification] = useState("");
  const [ipBan, setIpBan] = useState(false);
  const [atOnce, setAtOnce] = useState(false);
  const [tell, setTell] = useState(true);
  const [tried, setTried] = useState(false);
  const catalog = useCore<Reason[]>("/catalog", { fresh: 300, enabled: open });
  const chosen = useMemo(() => catalog.data?.filter(({ code }) => codes.has(code)) ?? [], [catalog.data, codes]);
  const punishing = resolution === "JUSTIFIED";
  const bans = may("punish.ip") && chosen.some(({ levels }) => levels.some(({ kind }) => kind === "BAN"));
  // With a security ban in force there is nothing left to keep quiet, so the Core punishes at once.
  const waits = punishing && nextBanWave !== null && !row.securityBan && chosen.some(({ banWave }) => banWave);
  const fired = flags.reduce((sum, flag) => sum + flag.flags, 0);

  const decide = useAction(() => send<CaseDetail>(`/cases/${row.id}/verdict`, {
    resolution, reasons: punishing ? [...codes] : [], ipBan: punishing && bans && ipBan, justification: justification.trim(),
    atOnce: waits && atOnce, tellReporters: tell,
  }), {
    done: (after) => after.approval ? "Sent to a second person for approval" : after.wave ? "Decided, waits for the ban wave" : `Case #${row.id} is decided`,
    refresh: ["/cases", "/players", "/punishments", "/dashboard", "/inbox"],
    then: onClose,
  });
  useLeaving((justification.trim() !== "" || codes.size > 0) && !decide.isSuccess, LEAVING);
  const submit = () => {
    setTried(true);
    if (resolution && justification.trim() && (!punishing || codes.size > 0)) {
      decide.mutate();
    }
  };

  return (
    <Modal wide open={open} onClose={onClose} onSubmit={submit}
      title={`Decide about ${row.player.name}`}
      description={`Case #${row.id} with ${reports.length ? plural(reports.length, "report") : "no reports"} and ${fired ? plural(fired, "anticheat flag") : "no anticheat flags"}.`}
      footer={(
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" tone={punishing ? "danger" : "primary"} busy={decide.isPending}>
            {resolution ? (punishing ? (waits && !atOnce ? "Decide for the ban wave" : "Decide and punish") : `Close as ${RESOLUTION[resolution].label.toLowerCase()}`) : "Decide"}
          </Button>
        </>
      )}>
      <fieldset className="verdicts" data-invalid={(tried && !resolution) || undefined}>
        <legend className="sr-only">Verdict</legend>
        {RESOLUTIONS.map((one) => (
          <label key={one} className="verdict" data-on={resolution === one || undefined}>
            <input type="radio" name="resolution" className="sr-only" checked={resolution === one} onChange={() => setResolution(one)} />
            <span className="verdict-dot" aria-hidden />
            <span><span className="strong">{RESOLUTION[one].label}</span><span className="small muted verdict-hint">{RESOLUTION[one].hint}</span></span>
          </label>
        ))}
      </fieldset>
      {tried && !resolution ? <p className="field-error" role="alert">Choose a verdict first</p> : null}
      <Reveal show={punishing}>
        <div className="stack gap-4">
          <Rules catalog={catalog.data} failed={catalog.error} detail={detail} codes={codes} setCodes={setCodes} missing={tried && codes.size === 0} />
          <Preview caseId={row.id} catalog={catalog.data} codes={codes} ipBan={bans && ipBan} />
          {waits ? (
            <Note icon={Waves}>
              <p>These reasons wait for the next ban wave, <When at={nextBanWave} />.</p>
              {may("waves.skip") ? <Tick checked={atOnce} onChange={setAtOnce} label="Punish at once instead" /> : null}
            </Note>
          ) : null}
          {bans ? (
            <Tick checked={ipBan} onChange={setIpBan} label="Ban the IP address too" hint="Keeps other accounts on the same connection out. Can hit family members." />
          ) : null}
        </div>
      </Reveal>
      <Field label="Why?" hint="Stays with the case and the punishment. The player does not see it." aside={justification.length > 800 ? `${justification.length}/1000` : undefined}
        error={tried && !justification.trim() ? "Write why you decided this way" : null}>
        <TextArea value={justification} onChange={setJustification} rows={3} maxLength={1000} />
      </Field>
      {reports.length ? <Tick checked={tell} onChange={setTell} label={`Tell the ${reports.length === 1 ? "reporter" : "reporters"} when it led to action`} /> : null}
    </Modal>
  );
}

/** What this verdict would do to this player, from the Core, so earlier offences count. */
function Preview({ caseId, catalog, codes, ipBan }: {
  caseId: number;
  catalog: Reason[] | undefined;
  codes: ReadonlySet<string>;
  ipBan: boolean;
}) {
  const [preview, setPreview] = useState<{ key: string; items: PlannedPunishment[] | null; error: unknown }>({ key: "", items: null, error: null });
  const key = [...codes].sort().join(",");
  useEffect(() => {
    if (!key) {
      return;
    }
    let stale = false;
    send<PlannedPunishment[]>(`/cases/${caseId}/verdict/preview`, { reasons: key.split(",") }).then(
      (items) => !stale && setPreview({ key, items, error: null }),
      (error: unknown) => !stale && setPreview({ key, items: null, error }),
    );
    return () => {
      stale = true;
    };
  }, [caseId, key]);
  return (
    <div className="planned" aria-live="polite" data-empty={key === "" || undefined} data-stale={(key !== "" && preview.key !== key) || undefined}>
      {key === "" ? <p className="muted">Choose a rule to see the punishment.</p>
        : preview.error ? <Failure compact error={preview.error} />
          : preview.items ? preview.items.map((one) => <Sentence key={one.kind} planned={one} catalog={catalog} ipBan={ipBan && one.kind === "BAN"} />)
            : <Waiting lines={1} />}
    </div>
  );
}

const KIND_ICON = { BAN: Ban, MUTE: MicOff, WARN: TriangleAlert };

/** One punishment, and below it where the player stands on the steps of each rule that leads to it. */
function Sentence({ planned: one, catalog, ipBan }: { planned: PlannedPunishment; catalog: Reason[] | undefined; ipBan: boolean }) {
  const Icon = KIND_ICON[one.kind];
  const length = (level: Level) => level.kind !== one.kind || level.duration === null ? levelText(level)
    : level.duration === "permanent" ? "permanent" : punishmentLength(isoSeconds(level.duration) ?? 0);
  return (
    <div className="sentence">
      <p className="sentence-name"><Icon size={18} aria-hidden />{planned(one)}{ipBan ? ", also by IP" : ""}</p>
      {one.reasons.map((name, index) => {
        const levels = catalog?.find((reason) => reason.name === name)?.levels ?? [];
        const now = Math.min(one.offences[index] ?? 1, levels.length) - 1;
        return (
          <div key={name} className="sentence-rule">
            <span className="soft">{name}, {(one.offences[index] ?? 1) > 1 ? `offence ${one.offences[index]}` : "first offence"}</span>
            {levels.length > 1 ? (
              <ol className="ladder" aria-label={`Steps for ${name}`}>
                {levels.map((level, step) => <li key={step} data-past={step < now || undefined} aria-current={step === now ? "step" : undefined}>{length(level)}</li>)}
              </ol>
            ) : null}
          </div>
        );
      })}
    </div>
  );
}

/** A verdict that waits for a second person: whether someone looks at it already, and what the viewer can do. */
function Approve({ detail, approval }: { detail: CaseDetail; approval: NonNullable<CaseDetail["approval"]> }) {
  const { summary: row, actions } = detail;
  const { recent } = useProof();
  const ask = useAsk();
  const { me } = useSession();
  const refresh = ["/cases", "/players", "/punishments", "/dashboard", "/inbox"];
  const path = `/cases/${row.id}`;
  const approve = useAction(() => recent(`Approve the ban of ${row.player.name}`, () => send(`${path}/approval`)), { done: "Approved and punished", refresh });
  const decline = useAction(async () => {
    const reason = await ask({ title: "Decline this verdict", body: `${approval.requestedBy.name} gets the case back.`, action: "Decline", reason: { label: "Why?", required: true, max: 1000 } });
    return send(`${path}/approval/decline`, { reason });
  }, { done: "Verdict declined", refresh });
  const withdraw = useAction(() => remove(`${path}/approval`), { done: "Verdict taken back", refresh });
  const take = useAction(() => send(`${path}/assign`, { assignee: me.id }), { refresh });
  const reviewer = row.assignee;
  const reviewers = me.owner ? "your role" : me.rules.approvedBy === "HIGHER" ? "a higher role" : "your role or a higher one";
  return (
    <div className="stack gap-4">
      <Note tone="high" icon={Hourglass}>
        <p>{approval.mine ? "You" : <PlayerLink person={approval.requestedBy} />} decided this <Ago at={approval.requestedAt} />. A permanent ban needs a second person.</p>
        <div aria-live="polite">
          <Swap id={reviewer?.id ?? "nobody"}>
            {reviewer ? (reviewer.id === me.id ? null : <p><PlayerLink person={reviewer} /> is reviewing it now.</p>)
              : <p>Nobody has taken it to review yet.{approval.mine ? ` Someone else with ${reviewers} has to.` : ""}</p>}
          </Swap>
        </div>
      </Note>
      <Outcome punishments={approval.punishments} ipBan={approval.ipBan} />
      <blockquote className="quote"><Linked text={approval.justification} /></blockquote>
      {actions.review ? (
        <div className="line">
          <Button tone="danger" busy={approve.isPending} onClick={() => approve.mutate()}>Approve and punish</Button>
          <Button busy={decline.isPending} onClick={() => decline.mutate()}>Decline</Button>
        </div>
      ) : approval.mine ? (
        <div><Button busy={withdraw.isPending} onClick={() => withdraw.mutate()}>Take verdict back</Button></div>
      ) : approval.mayApprove && (actions.take || actions.takeOver) ? (
        <div><Button tone={actions.take ? "primary" : "plain"} busy={take.isPending} onClick={() => take.mutate()}>{actions.take ? "Take case to review it" : "Take over the review"}</Button></div>
      ) : approval.mayApprove ? null : <p className="soft">Your role cannot approve it.</p>}
    </div>
  );
}

function Queued({ detail, wave }: { detail: CaseDetail; wave: NonNullable<CaseDetail["wave"]> }) {
  const { summary: row, nextBanWave } = detail;
  const { now, withdraw, drop } = useWaiting(row.id, row.player.name);
  return (
    <div className="stack gap-4">
      {wave.failure ? <Note tone="critical">The last ban wave could not carry this out: {wave.failure}</Note> : null}
      <Note icon={CalendarClock}>
        {nextBanWave ? <>Punished with the wave on <When at={nextBanWave} />.</> : "No ban wave is planned. Someone has to start one or punish now."}
      </Note>
      <Outcome punishments={wave.punishments} ipBan={wave.ipBan} />
      <p className="muted">Decided by <Who person={wave.decidedBy} /> <Ago at={wave.decidedAt} /></p>
      <blockquote className="quote"><Linked text={wave.justification} /></blockquote>
      <div className="line">
        {wave.mayPunishNow ? <Button tone="danger" busy={now.isPending} onClick={() => now.mutate()}>Punish now</Button> : null}
        {wave.mine ? <Button busy={withdraw.isPending} onClick={() => withdraw.mutate()}>Take verdict back</Button>
          : wave.mayDrop ? <Button busy={drop.isPending} onClick={() => drop.mutate()}>Drop verdict</Button> : null}
      </div>
    </div>
  );
}

function Closed({ detail }: { detail: CaseDetail }) {
  const { summary: row, decidedBy, justification, correctableUntil, punishments } = detail;
  const ask = useAsk();
  const reopen = useAction(async () => {
    await ask({
      title: "Change this verdict?",
      body: "The case opens again and you decide it anew. Punishments of the old verdict are lifted.",
      action: "Open case again",
    });
    return send(`/cases/${row.id}/reopen`);
  }, { done: `Case #${row.id} is open again`, refresh: ["/cases", "/players", "/punishments", "/dashboard"] });
  const resolution = row.resolution ? RESOLUTION[row.resolution] : null;
  return (
    <div className="stack gap-4">
      <div className="row gap-3">
        <span className={`stamp stamp-${resolution?.tone ?? "plain"}`} aria-hidden>
          <Check size={20} strokeWidth={2.5} opacity={0.25} />
          <m.span className="stamp-tick" initial={{ clipPath: "inset(0 100% 0 0)" }} animate={{ clipPath: "inset(0 0% 0 0)" }} transition={{ duration: 0.4, delay: 0.1 }}>
            <Check size={20} strokeWidth={2.5} />
          </m.span>
        </span>
        <div>
          <p className="verdict-name">{resolution?.label ?? "Closed"}</p>
          <p className="muted">By <Who person={decidedBy} />{row.decidedAt ? <> on <When at={row.decidedAt} /></> : null}</p>
        </div>
      </div>
      {justification ? <blockquote className="quote"><Linked text={justification} /></blockquote> : null}
      {punishments.length ? (
        <ul className="stack gap-2" aria-label={plural(punishments.length, "punishment")}>
          {punishments.map((one) => (
            <li key={one.id} className="row">
              <span className="row gap-1 grow"><PunishmentName type={one.type} /><Go to={punishmentPage(one.id)} className="muted">#{one.id}</Go></span>
              <PunishmentState punishment={one} />
            </li>
          ))}
        </ul>
      ) : null}
      {correctableUntil ? (
        <div className="line">
          <Button icon={PencilLine} busy={reopen.isPending} onClick={() => reopen.mutate()}>Change verdict</Button>
          <span className="muted small"><Left until={correctableUntil} /></span>
        </div>
      ) : null}
    </div>
  );
}
