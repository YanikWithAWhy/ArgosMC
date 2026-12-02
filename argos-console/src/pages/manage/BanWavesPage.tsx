import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CalendarClock, History, TriangleAlert, Waves } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { get, post, put } from "../../api/client";
import { keys } from "../../api/queries";
import type { BanWaves, BanWaveSettings, CaseDetail, Weekday } from "../../api/types";
import { formatDateTime, formatRelative } from "../../lib/format";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { EmptyLine, ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";

/*
 * Ban waves in one place: the main switch, the days and the window a wave runs in, the next wave, the verdicts waiting
 * for it and the last waves. Which reasons wait is set per reason in the catalogue.
 */

const DAYS: [Weekday, string][] = [["MONDAY", "Mon"], ["TUESDAY", "Tue"], ["WEDNESDAY", "Wed"], ["THURSDAY", "Thu"],
  ["FRIDAY", "Fri"], ["SATURDAY", "Sat"], ["SUNDAY", "Sun"]];

const BROWSER_ZONE = Intl.DateTimeFormat().resolvedOptions().timeZone;

type Draft = Pick<BanWaveSettings, "enabled" | "days" | "from" | "to">;

const draftOf = (settings: BanWaveSettings): Draft =>
  ({ enabled: settings.enabled, days: settings.days, from: settings.from, to: settings.to });

const sameDraft = (a: Draft, b: Draft) => a.enabled === b.enabled && a.from === b.from && a.to === b.to
  && [...a.days].sort().join() === [...b.days].sort().join();

export default function BanWavesPage() {
  const { can } = useSession();
  const allowed = can("waves.manage");
  const waves = useQuery({ queryKey: keys.waves, queryFn: () => get<BanWaves>("/waves"), enabled: allowed });
  if (!allowed) {
    return <p className="text-ink-2">Only staff who manage ban waves see this page.</p>;
  }
  if (waves.isPending) {
    return <Loading />;
  }
  if (waves.isError) {
    return <ErrorNote error={waves.error} />;
  }
  // Keyed by what is saved, so the form starts over from the stored settings after every save.
  return <Editor key={JSON.stringify(waves.data.settings)} data={waves.data} />;
}

function Editor({ data }: { data: BanWaves }) {
  const client = useQueryClient();
  const guarded = useStepUp();
  const { can } = useSession();
  const saved = draftOf(data.settings);
  const [draft, setDraft] = useState<Draft>(saved);
  const [confirm, setConfirm] = useState<"off" | "run" | null>(null);
  const done = (next: BanWaves) => {
    client.setQueryData(keys.waves, next);
    void client.invalidateQueries({ queryKey: keys.waveStatus });
    void client.invalidateQueries({ queryKey: keys.cases });
    setConfirm(null);
  };
  const save = useMutation({
    mutationFn: () => guarded((code) => put<BanWaves>("/waves", { ...draft, zone: BROWSER_ZONE }, code),
      draft.enabled ? "Change the ban waves" : "Switch ban waves off"),
    onSuccess: done,
  });
  const run = useMutation({
    mutationFn: () => guarded((code) => post<BanWaves>("/waves/run", undefined, code), "Run a ban wave now"),
    onSuccess: done,
  });
  const row = useMutation({
    mutationFn: ({ caseId, action }: { caseId: number; action: "now" | "drop" }) =>
      post<CaseDetail>(`/cases/${caseId}/wave/${action}`),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: keys.waves });
      void client.invalidateQueries({ queryKey: keys.cases });
    },
  });
  const dirty = !sameDraft(draft, saved);
  const waiting = data.queue.length;
  const turningOff = saved.enabled && !draft.enabled;
  const failure = [save.error, run.error, row.error].find((error) => error && !isStepUpCancelled(error));

  function submit() {
    if (turningOff && waiting > 0) {
      setConfirm("off");
    } else {
      save.mutate();
    }
  }

  function toggleDay(day: Weekday) {
    setDraft((current) => ({ ...current,
      days: current.days.includes(day) ? current.days.filter((d) => d !== day) : [...current.days, day] }));
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-[66ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Ban waves</h2>
        <p className="text-ink-2">
          Verdicts for reasons marked in the catalogue wait and are carried out together, at a random time within the
          window on the chosen days. Cheaters cannot tell which cheat gave them away. Staff allowed to punish immediately
          can still do so for a single verdict.
        </p>
      </div>

      <section aria-labelledby="wave-schedule" className="flex flex-col gap-5 rounded-xl border border-line bg-surface p-5">
        <label className="flex cursor-pointer items-center justify-between gap-6">
          <span className="flex flex-col">
            <span id="wave-schedule" className="text-[1.0625rem] font-semibold">Ban waves</span>
            <span className="text-[0.875rem] text-ink-2">
              {draft.enabled ? "On: marked verdicts wait for the next wave." : "Off: every verdict punishes immediately."}
            </span>
          </span>
          <input type="checkbox" role="switch" className="peer sr-only" checked={draft.enabled}
            onChange={(event) => setDraft((current) => ({ ...current, enabled: event.target.checked }))} />
          <span aria-hidden className={`switch peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2
            peer-focus-visible:outline-[var(--focus)] ${draft.enabled ? "switch-on" : ""}`}>
            <span className="switch-knob" />
          </span>
        </label>

        <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
          <legend className="mb-2 text-[0.8125rem] font-medium">Days</legend>
          <div className="flex flex-wrap gap-1.5">
            {DAYS.map(([day, label]) => {
              const on = draft.days.includes(day);
              return (
                <button key={day} type="button" aria-pressed={on} onClick={() => toggleDay(day)}
                  className={`min-w-14 rounded-full border px-3 py-1.5 text-[0.875rem] font-medium transition-colors
                    ${on ? "border-teal bg-teal-soft text-teal" : "border-line text-ink-2 hover:border-line-strong"}`}>
                  {label}
                </button>
              );
            })}
          </div>
          {draft.days.length === 0 ? <p className="text-[0.8125rem] text-danger">Choose at least one day.</p> : null}
        </fieldset>

        <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
          <legend className="mb-2 text-[0.8125rem] font-medium">Window</legend>
          <div className="flex flex-wrap items-center gap-2">
            <input type="time" aria-label="Window start" className="field w-32" value={draft.from}
              onChange={(event) => setDraft((current) => ({ ...current, from: event.target.value }))} />
            <span className="text-ink-2">to</span>
            <input type="time" aria-label="Window end" className="field w-32" value={draft.to}
              onChange={(event) => setDraft((current) => ({ ...current, to: event.target.value }))} />
          </div>
          <p className="text-[0.8125rem] text-ink-3">
            Each wave runs at a random minute within this window. Times are in {BROWSER_ZONE}
            {data.settings.zone !== BROWSER_ZONE && data.settings.enabled ? `; saved so far in ${data.settings.zone}` : ""}.
          </p>
          {draft.to <= draft.from ? <p className="text-[0.8125rem] text-danger">The window ends after it starts.</p> : null}
        </fieldset>

        {dirty ? (
          <div className="bar-rise flex flex-wrap items-center justify-between gap-3 rounded-lg border border-line-strong
            bg-surface-2/60 px-4 py-2.5">
            <span className="font-medium">
              {turningOff && waiting > 0 ? `Switching off carries out the ${waiting === 1 ? "waiting verdict"
                : `${waiting} waiting verdicts`} now.` : "Unsaved changes"}
            </span>
            <span className="flex gap-2">
              <Button variant="quiet" onClick={() => setDraft(saved)}>Reset</Button>
              <Button variant={turningOff && waiting > 0 ? "danger" : "primary"} pending={save.isPending}
                disabled={draft.days.length === 0 || draft.to <= draft.from} onClick={submit}>Save</Button>
            </span>
          </div>
        ) : null}
      </section>

      {failure ? <ErrorNote error={failure} /> : null}

      <section aria-labelledby="wave-next" className="flex flex-wrap items-center justify-between gap-4 rounded-xl
        border border-line bg-surface p-5">
        <div className="flex items-start gap-3">
          <CalendarClock aria-hidden className="mt-0.5 size-5 text-teal" />
          <div className="flex flex-col">
            <h3 id="wave-next" className="text-[1rem] font-semibold">Next wave</h3>
            <p className="text-ink-2">
              {data.settings.enabled && data.settings.nextAt
                ? <>{formatDateTime(data.settings.nextAt)} <span className="text-ink-3">· {formatRelative(data.settings.nextAt)}</span></>
                : "None while ban waves are off."}
            </p>
          </div>
        </div>
        <Button variant="danger" icon={<Waves aria-hidden className="size-4" />} disabled={waiting === 0}
          pending={run.isPending} onClick={() => setConfirm("run")}>Run wave now</Button>
      </section>

      <section aria-labelledby="wave-queue" className="flex flex-col gap-3">
        <h3 id="wave-queue" className="flex items-center gap-2 text-[1rem] font-semibold">
          Waiting <span className="text-[0.875rem] font-normal text-ink-3">{waiting}</span>
        </h3>
        {waiting === 0 ? <EmptyLine>No verdict waits for the next wave.</EmptyLine> : (
          <ul className="panel-in m-0 flex list-none flex-col gap-2 p-0">
            {data.queue.map((queued) => (
              <li key={queued.caseId} className={`flex flex-wrap items-center gap-x-4 gap-y-2 rounded-lg border px-4 py-3
                ${queued.failure ? "border-bronze/60 bg-bronze-soft/40" : "border-line bg-surface"}`}>
                <div className="flex min-w-[14rem] flex-1 flex-col gap-0.5">
                  <span>
                    <Link to={`/players/${queued.player.id}`} className="font-semibold text-ink">{queued.player.name}</Link>
                    <Link to={`/cases/${queued.caseId}`} className="ml-2 text-[0.875rem]">case #{queued.caseId}</Link>
                  </span>
                  <span className="text-[0.875rem] text-ink-2">
                    {queued.reasons.join(" and ")}{queued.ipBan ? ", with IP ban" : ""} · by {queued.decidedBy.name},{" "}
                    {formatRelative(queued.decidedAt)}
                  </span>
                  {queued.failure ? (
                    <span className="flex items-start gap-1.5 text-[0.8125rem] text-bronze">
                      <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" /> {queued.failure}
                    </span>
                  ) : null}
                </div>
                <span className="flex gap-1">
                  {can("waves.skip") ? (
                    <Button size="sm" variant="quiet" pending={row.isPending && row.variables?.caseId === queued.caseId
                      && row.variables.action === "now"}
                      onClick={() => row.mutate({ caseId: queued.caseId, action: "now" })}>Punish now</Button>
                  ) : null}
                  <Button size="sm" variant="quiet" pending={row.isPending && row.variables?.caseId === queued.caseId
                    && row.variables.action === "drop"}
                    onClick={() => row.mutate({ caseId: queued.caseId, action: "drop" })}>Drop</Button>
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section aria-labelledby="wave-recent" className="flex flex-col gap-3">
        <h3 id="wave-recent" className="flex items-center gap-2 text-[1rem] font-semibold">
          <History aria-hidden className="size-4 text-ink-3" /> Last waves
        </h3>
        {data.recent.length === 0 ? <EmptyLine>No wave has run yet.</EmptyLine> : (
          <ul className="m-0 flex list-none flex-col p-0">
            {data.recent.map((wave) => (
              <li key={wave.at} className="flex flex-wrap items-baseline justify-between gap-x-4 border-b border-line py-2
                last:border-b-0">
                <span>
                  <span className="font-medium">{wave.issued === 1 ? "One verdict" : `${wave.issued} verdicts`}</span>
                  {wave.failed > 0 ? <span className="text-bronze"> · {wave.failed} left waiting</span> : null}
                  <span className="text-ink-2">
                    {" "}· {wave.trigger === "switched_off" ? `when ${wave.by?.name ?? "someone"} switched waves off`
                      : wave.by ? `started by ${wave.by.name}` : "on schedule"}
                  </span>
                </span>
                <span className="text-[0.875rem] text-ink-3">{formatDateTime(wave.at)}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <Dialog open={confirm !== null} onClose={() => setConfirm(null)}
        title={confirm === "off" ? "Switch ban waves off?" : "Run a ban wave now?"}
        description={`${waiting === 1 ? "One verdict waits" : `${waiting} verdicts wait`}. ${confirm === "off"
          ? "Switching off carries them out now; after that every verdict punishes immediately."
          : "They are carried out now instead of at the next wave."}`}>
        <DialogActions>
          <Button variant="quiet" onClick={() => setConfirm(null)}>Cancel</Button>
          <Button variant="danger" pending={save.isPending || run.isPending}
            onClick={() => (confirm === "off" ? save.mutate() : run.mutate())}>
            {confirm === "off" ? "Switch off and carry out" : "Run wave now"}
          </Button>
        </DialogActions>
      </Dialog>
    </div>
  );
}
