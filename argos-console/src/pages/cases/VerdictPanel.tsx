import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CircleHelp, Clock, Gavel, ShieldCheck } from "lucide-react";
import { useEffect, useState, type ComponentType, type FormEvent } from "react";
import { post } from "../../api/client";
import { keys, useCatalog } from "../../api/queries";
import type { CaseDetail, CatalogReason, Resolution, VerdictPreview } from "../../api/types";
import { formatCatalogLevel, formatDuration, ordinal, RESOLUTION_NAMES } from "../../lib/format";
import { useUnsavedChanges } from "../../lib/useUnsavedChanges";
import { useSession } from "../../session/session";
import { ErrorNote, Meta, Notice, Section, Well, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, TextArea } from "../../ui/Field";
import { ReasonIcon } from "../../ui/ReasonIcon";

interface Outcome {
  value: Resolution;
  label: string;
  hint: string;
  icon: ComponentType<{ className?: string; "aria-hidden"?: boolean }>;
  tone: string;
}

const OUTCOMES: Outcome[] = [
  { value: "JUSTIFIED", label: "Justified", hint: "The player broke the rules. Then choose what they did.",
    icon: Gavel, tone: "hover:border-p1 data-[active=true]:border-p1 data-[active=true]:bg-p1-soft" },
  { value: "UNJUSTIFIED", label: "Unjustified", hint: "The player did nothing wrong. A security ban is lifted.",
    icon: ShieldCheck, tone: "hover:border-good data-[active=true]:border-good data-[active=true]:bg-good-soft" },
  { value: "UNCLEAR", label: "Unclear", hint: "Not enough evidence either way. A security ban is lifted.",
    icon: CircleHelp, tone: "hover:border-ink-3 data-[active=true]:border-ink-3 data-[active=true]:bg-surface-2" },
];

/** The heading of a group of choices in the verdict, styled like the label of a form field. */
const LEGEND = "mb-2 text-[0.8125rem] font-medium";

/**
 * The verdict of a case, decided in its own window: first whether the case was justified, then what the player
 * did and why. A justified verdict shows the punishments it will issue before anything happens.
 */
export function VerdictDialog({ detail, open, onClose }: { detail: CaseDetail; open: boolean; onClose: () => void }) {
  const { can } = useSession();
  const client = useQueryClient();
  const catalog = useCatalog();
  const [resolution, setResolution] = useState<Resolution | null>(null);
  const [reasons, setReasons] = useState<string[]>([]);
  const [ipBan, setIpBan] = useState(false);
  const [justification, setJustification] = useState("");
  const id = detail.summary.id;
  const preview = useQuery({
    queryKey: ["verdict-preview", id, reasons.toSorted().join(",")],
    queryFn: () => post<VerdictPreview[]>(`/cases/${id}/verdict/preview`, { reasons }),
    enabled: open && resolution === "JUSTIFIED" && reasons.length > 0,
    placeholderData: (previous) => previous,
  });
  const decide = useMutation({
    mutationFn: () => post<CaseDetail>(`/cases/${id}/verdict`, {
      resolution,
      reasons: resolution === "JUSTIFIED" ? reasons : [],
      ipBan: resolution === "JUSTIFIED" && ipBan,
      justification,
    }),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      void client.invalidateQueries({ queryKey: keys.players });
      onClose();
    },
  });

  useUnsavedChanges(justification.trim() !== "" && !decide.isSuccess,
    "Leave this case? The verdict you started writing will be lost.");

  const active = (catalog.data ?? []).filter((reason) => reason.active);
  const banning = reasons.length > 0 && (preview.data ?? []).some((item) => item.kind === "BAN");
  const ready = resolution !== null && justification.trim() !== "" && (resolution !== "JUSTIFIED" || reasons.length > 0);

  function submit(event: FormEvent) {
    event.preventDefault();
    if (ready) {
      decide.mutate();
    }
  }

  return (
    <Dialog open={open} onClose={onClose} size="wide" title={`Verdict on case #${id}`}
      description={`${detail.player.name}. After closing, you have five minutes to change the verdict.`}>
      <form onSubmit={submit} className="flex flex-col gap-6">
        <fieldset className="m-0 grid gap-2 border-0 p-0 sm:grid-cols-3">
          <legend className={LEGEND}>Was the case justified?</legend>
          {OUTCOMES.map((outcome) => {
            const Icon = outcome.icon;
            return (
              <label key={outcome.value} data-active={resolution === outcome.value}
                className={`flex cursor-pointer flex-col gap-2 rounded-lg border-2 border-line bg-surface p-4
                  transition-colors has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2
                  has-[:focus-visible]:outline-[var(--focus)] ${outcome.tone}`}>
                <input type="radio" name="resolution" value={outcome.value} checked={resolution === outcome.value}
                  onChange={() => setResolution(outcome.value)} className="sr-only" />
                <Icon aria-hidden className="size-6" />
                <span className="wide text-[1.0625rem] font-semibold">{outcome.label}</span>
                <span className="text-[0.8125rem] text-ink-2">{outcome.hint}</span>
              </label>
            );
          })}
        </fieldset>

        {resolution === "JUSTIFIED" ? (
          <>
            <ReasonPicker reasons={active} chosen={reasons} onChange={setReasons} />
            <PreviewList items={reasons.length > 0 ? preview.data ?? [] : []} pending={preview.isFetching} />
            {banning && can("punish.ip") ? (
              <label className="flex items-start gap-2.5">
                <input type="checkbox" checked={ipBan} onChange={(event) => setIpBan(event.target.checked)}
                  className="mt-1 accent-[var(--teal)]" />
                <span className="flex flex-col">
                  Also ban their internet connection (IP ban)
                  <span className="text-[0.8125rem] text-ink-2">
                    Every account that last played from the same connection is turned away too.
                  </span>
                </span>
              </label>
            ) : null}
          </>
        ) : null}

        {resolution ? (
          <Field label="Justification" hint="What did you see? Only staff read this. The player only sees the reasons.">
            <TextArea value={justification} onChange={(event) => setJustification(event.target.value)} rows={3} required />
          </Field>
        ) : null}

        {decide.isError ? <ErrorNote error={decide.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button type="submit" variant={resolution === "JUSTIFIED" ? "danger" : "primary"} disabled={!ready}
            pending={decide.isPending}>
            {resolution ? `Close as ${RESOLUTION_NAMES[resolution].toLowerCase()}` : "Choose a verdict"}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}

function ReasonPicker({ reasons, chosen, onChange }: {
  reasons: CatalogReason[];
  chosen: string[];
  onChange: (codes: string[]) => void;
}) {
  function toggle(code: string) {
    onChange(chosen.includes(code) ? chosen.filter((value) => value !== code) : [...chosen, code]);
  }
  return (
    <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
      <legend className={LEGEND}>What did the player do?</legend>
      <div className="grid gap-2 sm:grid-cols-2">
        {reasons.map((reason) => {
          const on = chosen.includes(reason.code);
          return (
            <button key={reason.code} type="button" aria-pressed={on} onClick={() => toggle(reason.code)}
              title={reason.description ?? undefined}
              className={`flex items-start gap-2.5 rounded-lg border px-3 py-2 text-left transition-colors
                ${on ? "border-teal bg-teal-soft" : "border-line hover:bg-surface-2"}`}>
              <span className={`mt-0.5 grid size-7 shrink-0 place-items-center rounded-md transition-colors
                ${on ? "bg-teal text-on-teal" : "bg-surface-2 text-ink-2"}`}>
                <ReasonIcon name={reason.icon} />
              </span>
              <span className="flex min-w-0 flex-col gap-0.5">
                <span className="font-medium">{reason.name}</span>
                <span className="text-[0.8125rem] text-ink-3">{reason.levels.map(formatCatalogLevel).join(", then ")}</span>
              </span>
            </button>
          );
        })}
      </div>
    </fieldset>
  );
}

const KIND_NAMES = { BAN: "Ban", MUTE: "Mute", WARN: "Warning" } as const;

/** What the verdict will issue for this player, from their earlier offences. */
function PreviewList({ items, pending }: { items: VerdictPreview[]; pending: boolean }) {
  if (items.length === 0) {
    return null;
  }
  return (
    <div aria-live="polite" className={pending ? "opacity-60" : ""}>
      <Well title="This verdict gives the player">
        <ul className="m-0 flex list-none flex-col gap-1 p-0">
          {items.map((item) => (
            <li key={item.kind}>
              <span className="font-semibold">
                {KIND_NAMES[item.kind]}
                {item.kind === "WARN" ? "" : item.seconds === null ? ", permanent" : `, ${formatDuration(item.seconds)}`}
              </span>
              <span className="text-ink-2">
                {" "}for {item.reasons.map((reason, index) => `${reason} (${ordinal(item.offences[index] ?? 1)} time)`).join(" and ")}
              </span>
            </li>
          ))}
        </ul>
      </Well>
    </div>
  );
}

/** A closed case: its verdict, and while it is fresh the way to change it. */
export function DecidedVerdict({ detail }: { detail: CaseDetail }) {
  const client = useQueryClient();
  const id = detail.summary.id;
  const secondsLeft = useSecondsUntil(detail.correctableUntil);
  const reopen = useMutation({
    mutationFn: () => post<CaseDetail>(`/cases/${id}/reopen`),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
    },
  });
  const resolution = detail.summary.resolution;
  return (
    <Section title="Verdict" id="verdict">
      <div className="flex flex-col gap-1">
        <p className={`font-semibold ${RESOLUTION_TONES[resolution ?? "UNCLEAR"]}`}>
          {resolution ? RESOLUTION_NAMES[resolution] : "Closed"}
        </p>
        {detail.justification ? <p className="whitespace-pre-line break-words">{detail.justification}</p> : null}
        <Meta>
          Decided by {detail.decidedBy?.name ?? "someone"}
          {detail.summary.decidedAt ? <>, <When at={detail.summary.decidedAt} /></> : null}
        </Meta>
      </div>
      {secondsLeft > 0 ? (
        <Notice icon={<Clock aria-hidden className="text-ink-2" />}>
          <p>
            You can change this verdict for another {Math.floor(secondsLeft / 60)}:
            {String(secondsLeft % 60).padStart(2, "0")} min. Changing it takes back the punishments it gave.
          </p>
          {reopen.isError ? <ErrorNote error={reopen.error} /> : null}
          <Button size="sm" pending={reopen.isPending} onClick={() => reopen.mutate()}>Change verdict</Button>
        </Notice>
      ) : null}
    </Section>
  );
}

const RESOLUTION_TONES: Record<Resolution, string> = {
  JUSTIFIED: "text-p1",
  UNJUSTIFIED: "text-good",
  UNCLEAR: "text-ink-2",
};

/** Counts down once a second until the given time. */
function useSecondsUntil(iso: string | null): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!iso) {
      return;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [iso]);
  return iso ? Math.max(0, Math.floor((new Date(iso).getTime() - now) / 1000)) : 0;
}
