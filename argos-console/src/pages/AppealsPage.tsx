import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Gavel, ShieldCheck, ShieldX } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Link, useSearchParams } from "react-router";
import { get, post, query } from "../api/client";
import type { Appeal, Appeals, AppealStatus } from "../api/types";
import { formatEnd } from "../lib/format";
import { Empty, ErrorNote, Loading, PunishmentTag, When } from "../ui/bits";
import { Button } from "../ui/Button";
import { Dialog } from "../ui/Dialog";
import { Field, TextArea } from "../ui/Field";

export const APPEALS_KEY = ["appeals"] as const;

const FILTERS: { value: AppealStatus | "ALL"; label: string }[] = [
  { value: "OPEN", label: "Open" },
  { value: "ACCEPTED", label: "Accepted" },
  { value: "REJECTED", label: "Turned down" },
  { value: "ALL", label: "All" },
];

const STATUS: Record<AppealStatus, { label: string; tone: string }> = {
  OPEN: { label: "open", tone: "bg-p3-soft text-p3" },
  ACCEPTED: { label: "accepted", tone: "bg-good-soft text-good" },
  REJECTED: { label: "turned down", tone: "bg-surface-2 text-ink-2" },
};

/** Appeals against bans and mutes: open ones first, each with the punishment it is about. */
export function AppealsPage() {
  const [params, setParams] = useSearchParams();
  const status = params.get("status") ?? "OPEN";
  const appeals = useQuery({
    queryKey: [...APPEALS_KEY, status],
    queryFn: () => get<Appeals>(`/appeals${query({ status })}`),
    refetchInterval: 30_000,
  });
  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6 px-4 pb-16 pt-6">
      <div className="flex flex-col gap-3">
        <div className="flex items-baseline justify-between gap-2">
          <h1>Appeals</h1>
          {appeals.data ? <span className="text-ink-3">{appeals.data.open} open</span> : null}
        </div>
        {appeals.data && !appeals.data.enabled ? (
          <p className="text-[0.875rem] text-ink-2">
            Appeals are switched off in the Core, so players cannot send new ones. Switch them on with
            {" "}<code>ARGOS_APPEALS=true</code>.
          </p>
        ) : null}
        <div role="tablist" aria-label="Which appeals" className="flex w-fit gap-1 rounded-lg bg-surface-2 p-1">
          {FILTERS.map((option) => (
            <button key={option.value} role="tab" type="button" aria-selected={status === option.value}
              onClick={() => setParams(option.value === "OPEN" ? {} : { status: option.value }, { replace: true })}
              className={`rounded-md px-3 py-1.5 text-[0.8125rem] font-medium ${status === option.value
                ? "bg-surface text-ink shadow-[0_1px_2px_rgb(6_25_31/0.12)]" : "text-ink-2 hover:text-ink"}`}>
              {option.label}
            </button>
          ))}
        </div>
      </div>
      {appeals.isPending ? <Loading /> : appeals.isError ? <ErrorNote error={appeals.error} />
        : appeals.data.appeals.length === 0 ? (
          <Empty title={status === "OPEN" ? "No open appeals" : "No appeals here"}>
            Banned players appeal on the appeal page, muted ones with /appeal in game.
          </Empty>
        ) : (
          <ul className="m-0 flex list-none flex-col gap-4 p-0">
            {appeals.data.appeals.map((appeal) => (
              <AppealCard key={appeal.id} appeal={appeal} mayDecide={appeals.data.mayDecide} />
            ))}
          </ul>
        )}
    </div>
  );
}

function AppealCard({ appeal, mayDecide }: { appeal: Appeal; mayDecide: boolean }) {
  const punishment = appeal.punishment;
  return (
    <li className="flex flex-col gap-3 rounded-lg border border-line bg-surface p-4">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <Link to={`/players/${appeal.player.id}`} className="font-semibold">{appeal.player.name}</Link>
        <span className={`rounded px-1.5 py-0.5 text-xs font-semibold ${STATUS[appeal.status].tone}`}>
          {STATUS[appeal.status].label}
        </span>
        <span className="text-[0.8125rem] text-ink-3">
          {appeal.source === "WEB" ? "on the appeal page" : "with /appeal in game"}, <When at={appeal.createdAt} />
        </span>
      </div>
      {punishment ? (
        <div className="flex flex-col gap-1 rounded-md bg-surface-2 px-3 py-2 text-[0.875rem]">
          <span className="flex flex-wrap items-center gap-2">
            <PunishmentTag type={punishment.type} />
            <span className="font-medium">{punishment.reasons.join(", ") || "No catalogue reason"}</span>
            <span className="text-ink-3">#{punishment.id}</span>
            {punishment.caseId ? <Link to={`/cases/${punishment.caseId}`} className="link">case #{punishment.caseId}</Link> : null}
          </span>
          <span className="text-[0.8125rem] text-ink-2">
            {punishment.issuedBy ? `By ${punishment.issuedBy.name}` : "By Argos"}, <When at={punishment.startsAt} />.{" "}
            {punishment.revokedAt ? "Revoked." : `Ends: ${formatEnd(punishment.type, punishment.endsAt)}.`}
          </span>
          {punishment.justification ? (
            <span className="whitespace-pre-line break-words text-[0.8125rem] text-ink-2">{punishment.justification}</span>
          ) : null}
        </div>
      ) : null}
      <blockquote className="m-0 whitespace-pre-line break-words border-l-2 border-line-strong pl-3">{appeal.text}</blockquote>
      {appeal.status === "OPEN" ? (
        mayDecide ? <DecideButton appeal={appeal} /> : (
          <p className="text-[0.8125rem] text-ink-3">Your role may not answer appeals.</p>
        )
      ) : (
        <div className="flex flex-col gap-1 text-[0.875rem]">
          <span className="text-[0.8125rem] text-ink-3">
            {appeal.status === "ACCEPTED" ? "Accepted" : "Turned down"}
            {appeal.decidedBy ? ` by ${appeal.decidedBy.name}` : ""}
            {appeal.decidedAt ? <>, <When at={appeal.decidedAt} /></> : null}
          </span>
          {appeal.reply ? <p className="whitespace-pre-line break-words">{appeal.reply}</p> : null}
          {appeal.note ? (
            <p className="whitespace-pre-line break-words rounded-md bg-surface-2 px-3 py-2 text-[0.8125rem] text-ink-2">
              <span className="font-semibold text-ink">Internal note: </span>{appeal.note}
            </p>
          ) : null}
        </div>
      )}
    </li>
  );
}

function DecideButton({ appeal }: { appeal: Appeal }) {
  const [open, setOpen] = useState(false);
  return (
    <div>
      <Button variant="primary" icon={<Gavel aria-hidden className="size-4" />} onClick={() => setOpen(true)}>
        Decide the appeal
      </Button>
      {open ? <DecideDialog appeal={appeal} onClose={() => setOpen(false)} /> : null}
    </div>
  );
}

/** The decision on an appeal, in its own window like a case's verdict: the outcome, the answer and a note. */
function DecideDialog({ appeal, onClose }: { appeal: Appeal; onClose: () => void }) {
  const client = useQueryClient();
  const [accept, setAccept] = useState<boolean | null>(null);
  const [reply, setReply] = useState("");
  const [note, setNote] = useState("");
  const decide = useMutation({
    mutationFn: () => post(`/appeals/${appeal.id}/decide`, { accept, reply, note }),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: APPEALS_KEY });
      void client.invalidateQueries({ queryKey: ["punishments"] });
      onClose();
    },
  });
  const revoked = appeal.punishment?.revokedAt != null;
  const mayRevoke = revoked || (appeal.punishment?.mayRevoke ?? false);
  const ready = accept !== null && reply.trim() !== "";
  const outcomes = [
    { value: true, label: revoked ? "Accept" : "Accept and revoke", icon: ShieldCheck, disabled: !mayRevoke,
      hint: !mayRevoke ? "Your role cannot revoke this punishment. Someone who can has to accept the appeal."
        : revoked ? "The punishment has already been revoked." : "The punishment ends at once.",
      tone: "hover:border-good data-[active=true]:border-good data-[active=true]:bg-good-soft" },
    { value: false, label: "Turn down", icon: ShieldX, disabled: false, hint: "The punishment stays in force.",
      tone: "hover:border-p1 data-[active=true]:border-p1 data-[active=true]:bg-p1-soft" },
  ];
  function submit(event: FormEvent) {
    event.preventDefault();
    if (ready) {
      decide.mutate();
    }
  }
  return (
    <Dialog open onClose={onClose} size="wide" title={`Appeal of ${appeal.player.name}`}
      description={appeal.punishment ? `Against punishment #${appeal.punishment.id}.` : undefined}>
      <form onSubmit={submit} className="flex flex-col gap-6">
        <blockquote className="m-0 max-h-48 overflow-y-auto whitespace-pre-line break-words border-l-2
          border-line-strong pl-3 text-ink-2">{appeal.text}</blockquote>
        <fieldset className="m-0 grid gap-2 border-0 p-0 sm:grid-cols-2">
          <legend className="mb-2 text-[0.8125rem] font-medium">Your decision</legend>
          {outcomes.map((outcome) => {
            const Icon = outcome.icon;
            return (
              <label key={String(outcome.value)} data-active={accept === outcome.value}
                className={`flex flex-col gap-2 rounded-xl border-2 border-line bg-surface p-4 transition-colors
                  has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2
                  has-[:focus-visible]:outline-[var(--focus)] ${outcome.disabled ? "cursor-not-allowed opacity-55"
                  : `cursor-pointer ${outcome.tone}`}`}>
                <input type="radio" name="decision" checked={accept === outcome.value} disabled={outcome.disabled}
                  onChange={() => setAccept(outcome.value)} className="sr-only" />
                <Icon aria-hidden className="size-6" />
                <span className="wide text-[1.0625rem] font-semibold">{outcome.label}</span>
                <span className="text-[0.8125rem] text-ink-2">{outcome.hint}</span>
              </label>
            );
          })}
        </fieldset>
        <Field label="Message to the player" hint="The player reads it on the appeal page, or with /appeal in game.">
          <TextArea value={reply} onChange={(event) => setReply(event.target.value)} rows={3} maxLength={1000} required />
        </Field>
        <Field label="Internal note (optional)" hint="Only staff read it.">
          <TextArea value={note} onChange={(event) => setNote(event.target.value)} rows={2} maxLength={1000} />
        </Field>
        {decide.isError ? <ErrorNote error={decide.error} /> : null}
        <div className="flex flex-wrap justify-end gap-2">
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button type="submit" variant={accept === false ? "danger" : "primary"} disabled={!ready}
            pending={decide.isPending}>
            {accept === null ? "Choose a decision" : accept ? (revoked ? "Accept" : "Accept and revoke") : "Turn down"}
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
