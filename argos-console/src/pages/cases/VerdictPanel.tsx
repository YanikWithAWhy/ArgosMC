import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CircleHelp, Gavel, ShieldCheck, TriangleAlert, Waves } from "lucide-react";
import { useState, type ComponentType, type FormEvent } from "react";
import { post } from "../../api/client";
import { keys, useCatalog } from "../../api/queries";
import type { CaseDetail, CatalogReason, Resolution, VerdictPreview } from "../../api/types";
import { formatCatalogLevel, formatDateTime, formatDuration, ordinal, RESOLUTION_NAMES } from "../../lib/format";
import { useUnsavedChanges } from "../../lib/useUnsavedChanges";
import { useSession } from "../../session/session";
import { ErrorNote, Well } from "../../ui/bits";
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
  { value: "JUSTIFIED", label: "Justified", hint: "The player broke the rules. Then choose the offences.",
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
export function VerdictDialog({ detail, open, onClose, onAwaitingApproval }: {
  detail: CaseDetail;
  open: boolean;
  onClose: () => void;
  /** The verdict bans permanently and waits for a second person */
  onAwaitingApproval?: () => void;
}) {
  const { me, can } = useSession();
  const minutes = me.rules.correctionMinutes;
  const client = useQueryClient();
  const catalog = useCatalog();
  const [resolution, setResolution] = useState<Resolution | null>(null);
  const [reasons, setReasons] = useState<string[]>([]);
  const [ipBan, setIpBan] = useState(false);
  const [atOnce, setAtOnce] = useState(false);
  const [tellReporters, setTellReporters] = useState(true);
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
      atOnce: resolution === "JUSTIFIED" && waits && atOnce,
      tellReporters: resolution === "JUSTIFIED" && reporters > 0 && tellReporters,
    }),
    onSuccess: (updated) => {
      client.setQueryData(keys.case(id), updated);
      void client.invalidateQueries({ queryKey: keys.cases });
      void client.invalidateQueries({ queryKey: keys.players });
      onClose();
      if (updated.approval) {
        onAwaitingApproval?.();
      }
    },
  });

  useUnsavedChanges(justification.trim() !== "" && !decide.isSuccess,
    "Leave this case? The verdict you started writing will be lost.");

  const active = (catalog.data ?? []).filter((reason) => reason.active);
  // The Core decides; this only says so: waves on, a chosen reason marked, and no security ban to lift.
  const waits = detail.nextBanWave !== null && !detail.summary.securityBan
    && active.some((reason) => reason.banWave && reasons.includes(reason.code));
  // Whoever decides is not told; they know already.
  const reporters = new Set(detail.reports.map((report) => report.reporter.id)
    .filter((reporter) => reporter !== me.id && reporter !== detail.player.id)).size;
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
      description={`${detail.player.name}. ${minutes === 0 ? "A verdict stays as it is once given."
        : `After closing, you have ${minutes === 1 ? "one minute" : `${minutes} minutes`} to change the verdict.`}`}>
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
            {waits ? (
              <div className="flex flex-col gap-2 rounded-lg border border-line bg-surface-2/50 p-3">
                <p className="flex items-start gap-2">
                  <Waves aria-hidden className="mt-0.5 size-4 shrink-0 text-teal" />
                  <span>
                    {atOnce ? "This verdict punishes immediately."
                      : `This verdict waits for the next ban wave, ${formatDateTime(detail.nextBanWave!)}. Until then the `
                        + "player plays on and sees nothing."}
                  </span>
                </p>
                {can("waves.skip") ? (
                  <label className="flex cursor-pointer items-start gap-2.5">
                    <input type="checkbox" checked={atOnce} onChange={(event) => setAtOnce(event.target.checked)}
                      className="mt-1 accent-[var(--bronze)]" />
                    <span className="flex flex-col">
                      <span className="flex items-center gap-1.5">
                        Punish immediately
                        <TriangleAlert aria-hidden className="size-3.5 text-bronze" />
                      </span>
                      <span className="text-[0.8125rem] text-ink-2">
                        For a player who harms others right now. It tells the player which cheat was seen.
                      </span>
                    </span>
                  </label>
                ) : null}
              </div>
            ) : null}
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
            <label className={`flex items-start gap-2.5 ${reporters > 0 ? "cursor-pointer" : "cursor-not-allowed opacity-50"}`}>
              <input type="checkbox" checked={reporters > 0 && tellReporters} disabled={reporters === 0}
                onChange={(event) => setTellReporters(event.target.checked)} className="mt-1 accent-[var(--teal)]" />
              <span className="flex flex-col">
                Notify reporters
                <span className="text-[0.8125rem] text-ink-2">
                  {reporters === 0 ? "Nobody reported this case."
                    : `${reporters === 1 ? "1 reporter" : `${reporters} reporters`} will be notified`
                      + `${waits && !atOnce ? " after the ban wave" : ""}.`}
                </span>
              </span>
            </label>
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
