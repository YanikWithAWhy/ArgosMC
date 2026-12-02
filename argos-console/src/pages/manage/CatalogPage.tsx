import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Plus, X } from "lucide-react";
import { useState, type FormEvent } from "react";
import { post, put } from "../../api/client";
import { keys, useCatalog, useWaveStatus } from "../../api/queries";
import type { CatalogReason, Level, ReasonKind } from "../../api/types";
import { formatCatalogLevel, ordinal } from "../../lib/format";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input, TextArea } from "../../ui/Field";
import { REASON_ICONS, ReasonIcon } from "../../ui/ReasonIcon";

/**
 * The reasons staff punish for. Each repeat offence moves one level down the list, and every level says what
 * follows: a warning first, say, then a mute, then a ban. Everyone reads the catalogue; staff allowed to change it do.
 */
export default function CatalogPage() {
  const { can } = useSession();
  const catalog = useCatalog();
  const [editing, setEditing] = useState<CatalogReason | "new" | null>(null);
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex max-w-[64ch] flex-col gap-1">
          <h2 className="text-[1.25rem]">Punishment catalogue</h2>
          <p className="text-ink-2">
            Each repeat offence moves to the next level, which can be a warning, a mute or a ban. After the last level
            it stays there. Changes apply to the next punishment right away.
          </p>
        </div>
        {can("catalog.edit") ? (
          <Button variant="primary" icon={<Plus aria-hidden className="size-4" />} onClick={() => setEditing("new")}>
            Add reason
          </Button>
        ) : null}
      </div>
      {catalog.isPending ? <Loading /> : catalog.isError ? <ErrorNote error={catalog.error} /> : (
        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">Reason</th>
                <th scope="col" className="py-2 pr-4 font-medium">1st, 2nd, 3rd offence…</th>
                {can("catalog.edit") ? <th scope="col" className="py-2 font-medium"><span className="sr-only">Actions</span></th> : null}
              </tr>
            </thead>
            <tbody>
              {catalog.data.map((reason) => (
                <tr key={reason.id} className={`border-b border-line align-top ${reason.active ? "" : "text-ink-3"}`}>
                  <td className="py-2.5 pr-4">
                    <span className="flex items-start gap-2.5">
                      <span className="mt-0.5 grid size-7 shrink-0 place-items-center rounded-md bg-surface-2 text-ink-2">
                        <ReasonIcon name={reason.icon} />
                      </span>
                      <span>
                        <span className="font-medium">{reason.name}</span>
                        {reason.active ? null : <span className="ml-2 text-xs">switched off</span>}
                        {reason.anticheat ? (
                          <span className="ml-2 rounded bg-surface-2 px-1.5 py-0.5 text-xs font-semibold text-ink-2"
                            title="A justified verdict with this reason confirms anticheat flags">cheating</span>
                        ) : null}
                        {reason.banWave ? (
                          <span className="ml-2 rounded bg-teal-soft px-1.5 py-0.5 text-xs font-semibold text-teal"
                            title="A justified verdict with this reason waits for the next ban wave">ban wave</span>
                        ) : null}
                        <span className="block text-[0.8125rem] text-ink-3">{reason.code}</span>
                        {reason.description ? <span className="block max-w-[52ch] text-[0.8125rem] text-ink-2">{reason.description}</span> : null}
                      </span>
                    </span>
                  </td>
                  <td className="dense py-2.5 pr-4">
                    <ol className="m-0 flex list-none flex-wrap gap-1.5 p-0">
                      {reason.levels.map((level, index) => (
                        <li key={index} className={`rounded px-1.5 py-0.5 text-[0.8125rem] font-medium
                          ${level.kind === "BAN" ? "bg-p1-soft text-p1" : level.kind === "MUTE" ? "bg-p2-soft text-p2" : "bg-p3-soft text-p3"}`}>
                          {formatCatalogLevel(level)}
                        </li>
                      ))}
                    </ol>
                  </td>
                  {can("catalog.edit") ? (
                    <td className="py-1.5 text-right">
                      <Button size="sm" variant="quiet" onClick={() => setEditing(reason)}>Edit</Button>
                    </td>
                  ) : null}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {editing !== null ? (
        <ReasonDialog key={editing === "new" ? "new" : editing.id} reason={editing === "new" ? null : editing}
          onClose={() => setEditing(null)} />
      ) : null}
    </div>
  );
}

type Unit = "M" | "H" | "D" | "permanent";

/** A level as the form edits it. */
interface Draft {
  kind: ReasonKind;
  amount: string;
  unit: Unit;
}

function toDraft(level: Level): Draft {
  if (level.kind === "WARN") {
    return { kind: "WARN", amount: "1", unit: "D" };
  }
  if (!level.duration || level.duration.toLowerCase() === "permanent") {
    return { kind: level.kind, amount: "1", unit: "permanent" };
  }
  const match = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?)?$/i.exec(level.duration);
  const [, days, hours, minutes] = match ?? [];
  if (days && !hours && !minutes) {
    return { kind: level.kind, amount: days, unit: "D" };
  }
  if (hours && !days && !minutes) {
    return { kind: level.kind, amount: hours, unit: "H" };
  }
  if (minutes && !days && !hours) {
    return { kind: level.kind, amount: minutes, unit: "M" };
  }
  return { kind: level.kind, amount: "1", unit: "D" };
}

function toLevel(draft: Draft): Level {
  if (draft.kind === "WARN") {
    return { kind: "WARN", duration: null };
  }
  if (draft.unit === "permanent") {
    return { kind: draft.kind, duration: "permanent" };
  }
  return { kind: draft.kind, duration: draft.unit === "D" ? `P${draft.amount}D` : `PT${draft.amount}${draft.unit}` };
}

function ReasonDialog({ reason, onClose }: { reason: CatalogReason | null; onClose: () => void }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const [code, setCode] = useState(reason?.code ?? "");
  const [name, setName] = useState(reason?.name ?? "");
  const [icon, setIcon] = useState(reason?.icon ?? "gavel");
  const [levels, setLevels] = useState<Draft[]>(reason?.levels.map(toDraft)
    ?? [{ kind: "WARN", amount: "1", unit: "D" }, { kind: "MUTE", amount: "6", unit: "H" }, { kind: "BAN", amount: "7", unit: "D" }]);
  const [description, setDescription] = useState(reason?.description ?? "");
  const [active, setActive] = useState(reason?.active ?? true);
  const [anticheat, setAnticheat] = useState(reason?.anticheat ?? false);
  const [banWave, setBanWave] = useState(reason?.banWave ?? false);
  const waves = useWaveStatus();
  const save = useMutation({
    mutationFn: () => {
      const body = { code, name, icon, levels: levels.map(toLevel), description, active, anticheat, banWave,
        sortOrder: reason?.sortOrder ?? 100 };
      return guarded(() => reason ? put<CatalogReason[]>(`/catalog/${reason.id}`, body) : post<CatalogReason[]>("/catalog", body));
    },
    onSuccess: (updated) => {
      client.setQueryData(keys.catalog, updated);
      onClose();
    },
  });

  function setLevel(index: number, change: Partial<Draft>) {
    setLevels((current) => current.map((level, i) => i === index ? { ...level, ...change } : level));
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    save.mutate();
  }

  return (
    <Dialog open onClose={onClose} size="wide" title={reason ? `Edit ${reason.name}` : "Add a reason"}>
      <form onSubmit={submit} className="flex flex-col gap-5">
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Name players see">
            <Input name="name" value={name} onChange={(event) => setName(event.target.value)} maxLength={64} required />
          </Field>
          <Field label="Code staff type" hint={reason ? "Cannot be changed." : "Lowercase, e.g. ad_spam"}>
            <Input name="code" value={code} onChange={(event) => setCode(event.target.value.toLowerCase())}
              disabled={reason !== null} pattern="[a-z0-9_]{2,32}" autoComplete="off" spellCheck={false} required />
          </Field>
        </div>
        <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
          <legend className="mb-1 text-[0.8125rem] font-medium">Icon</legend>
          <div className="flex flex-wrap gap-1.5">
            {Object.entries(REASON_ICONS).map(([key, { icon: Icon, label }]) => (
              <label key={key} title={label} className={`grid size-9 cursor-pointer place-items-center rounded-md border
                transition-colors has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-[var(--focus)]
                ${icon === key ? "border-teal bg-teal text-on-teal" : "border-line text-ink-2 hover:bg-surface-2 hover:text-ink"}`}>
                <input type="radio" name="reason-icon" value={key} checked={icon === key} onChange={() => setIcon(key)}
                  className="sr-only" aria-label={label} />
                <Icon aria-hidden className="size-4" />
              </label>
            ))}
          </div>
        </fieldset>
        <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
          <legend className="mb-1 text-[0.8125rem] font-medium">Punishment for each offence</legend>
          {levels.map((level, index) => (
            <div key={index} className="flex flex-wrap items-center gap-2">
              <span className="w-24 text-[0.8125rem] text-ink-3">{ordinal(index + 1)} offence</span>
              <select aria-label={`Kind for the ${ordinal(index + 1)} offence`} value={level.kind}
                onChange={(event) => setLevel(index, { kind: event.target.value as ReasonKind })} className="field w-auto">
                <option value="WARN">Warning</option>
                <option value="MUTE">Mute</option>
                <option value="BAN">Ban</option>
              </select>
              {level.kind === "WARN" ? null : (
                <>
                  {level.unit === "permanent" ? null : (
                    <input aria-label={`Length of the ${ordinal(index + 1)} offence`} type="number" min={1} value={level.amount}
                      onChange={(event) => setLevel(index, { amount: event.target.value })} className="field w-20" required />
                  )}
                  <select aria-label={`Unit for the ${ordinal(index + 1)} offence`} value={level.unit}
                    onChange={(event) => setLevel(index, { unit: event.target.value as Unit })} className="field w-auto">
                    <option value="M">minutes</option>
                    <option value="H">hours</option>
                    <option value="D">days</option>
                    <option value="permanent">permanent</option>
                  </select>
                </>
              )}
              {levels.length > 1 ? (
                <button type="button" aria-label={`Remove the ${ordinal(index + 1)} offence`}
                  onClick={() => setLevels((current) => current.filter((_, i) => i !== index))}
                  className="grid size-9 place-items-center rounded-md text-ink-3 hover:bg-surface-2 hover:text-ink">
                  <X aria-hidden className="size-4" />
                </button>
              ) : null}
            </div>
          ))}
          {levels.length < 10 ? (
            <div>
              <Button size="sm" variant="quiet" icon={<Plus aria-hidden className="size-4" />}
                onClick={() => setLevels((current) => [...current, { ...(current.at(-1) ?? { kind: "BAN", amount: "1", unit: "D" }) }])}>
                Add a level
              </Button>
            </div>
          ) : null}
          <p className="text-[0.8125rem] text-ink-3">After the last level, every further offence gets the last level again.</p>
        </fieldset>
        <Field label="Guidance for staff" hint="Optional: examples that count and examples that do not.">
          <TextArea value={description} onChange={(event) => setDescription(event.target.value)} maxLength={500} />
        </Field>
        <label className="flex items-center gap-2.5">
          <input type="checkbox" checked={active} onChange={(event) => setActive(event.target.checked)}
            className="accent-[var(--teal)]" />
          Staff can choose this reason
        </label>
        <label className="flex items-start gap-2.5">
          <input type="checkbox" checked={anticheat} onChange={(event) => setAnticheat(event.target.checked)}
            className="mt-1 accent-[var(--teal)]" />
          <span className="flex flex-col">
            <span>This reason is cheating</span>
            <span className="text-[0.8125rem] text-ink-3">
              A justified verdict with it confirms the anticheat checks that flagged the player. Verdicts for other
              reasons do not count for any check.
            </span>
          </span>
        </label>
        <label className="flex items-start gap-2.5">
          <input type="checkbox" checked={banWave} onChange={(event) => setBanWave(event.target.checked)}
            className="mt-1 accent-[var(--teal)]" />
          <span className="flex flex-col">
            <span>Waits for the ban wave</span>
            <span className="text-[0.8125rem] text-ink-3">
              A justified verdict with it is carried out with the next ban wave instead of immediately, so the player
              cannot tell which cheat was seen.
              {waves.data && !waves.data.enabled ? " Ban waves are off; set them up under Manage, Ban waves." : ""}
            </span>
          </span>
        </label>
        {save.isError && !isStepUpCancelled(save.error) ? <ErrorNote error={save.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={save.isPending}>{reason ? "Save changes" : "Add reason"}</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
