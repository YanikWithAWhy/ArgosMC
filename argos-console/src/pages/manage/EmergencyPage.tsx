import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { del, get, post } from "../../api/client";
import type { EmergencyState } from "../../api/types";
import { formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { ErrorNote, Loading } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Field, TextArea } from "../../ui/Field";

/**
 * Normally punishments are verdicts of cases. While the emergency mode is on, staff can also use /punish in game,
 * e.g. during a wave of cheaters while the Console is down. It ends by itself after 24 hours.
 */
export default function EmergencyPage() {
  const { can } = useSession();
  const client = useQueryClient();
  const guarded = useStepUp();
  const [justification, setJustification] = useState("");
  const state = useQuery({ queryKey: ["emergency"], queryFn: () => get<EmergencyState>("/emergency") });
  const update = (next: EmergencyState) => {
    client.setQueryData(["emergency"], next);
    void client.invalidateQueries({ queryKey: ["dashboard"] });
  };
  const enable = useMutation({
    mutationFn: () => guarded(() => post<EmergencyState>("/emergency", { justification })),
    onSuccess: (next) => {
      setJustification("");
      update(next);
    },
  });
  const disable = useMutation({ mutationFn: () => guarded(() => del<EmergencyState>("/emergency")), onSuccess: update });

  function submit(event: FormEvent) {
    event.preventDefault();
    enable.mutate();
  }

  if (state.isPending) {
    return <Loading />;
  }
  if (state.isError) {
    return <ErrorNote error={state.error} />;
  }
  const current = state.data.emergency;
  const failure = [enable.error, disable.error].find((error) => error && !isStepUpCancelled(error));
  return (
    <div className="flex max-w-[64ch] flex-col gap-6">
      <div className="flex flex-col gap-1">
        <h2 className="text-[1.25rem]">Emergency mode</h2>
        <p className="text-ink-2">
          Normally punishments are the verdicts of cases. In emergency mode, staff allowed to punish in game can also
          use /punish, recorded as emergency punishments. It ends by itself after 24 hours. Whoever may switch it here
          can also do so with /argos emergency in game.
        </p>
      </div>
      {state.data.inGamePunishmentsByConfig ? (
        <p className="rounded-md border border-line bg-surface-2 p-3">
          The config of a proxy or standalone server allows /punish in game at any time, so the emergency mode
          changes nothing there.
        </p>
      ) : null}
      {current ? (
        <div className="flex flex-col gap-3 rounded-xl border border-danger/50 bg-danger-soft p-4">
          <p className="wide text-[1.0625rem] font-semibold">On until {formatDateTime(current.until)}</p>
          <p>Switched on by {current.enabledBy.name} at {formatDateTime(current.since)}: “{current.justification}”</p>
          {can("emergency.switch") ? (
            <div><Button pending={disable.isPending} onClick={() => disable.mutate()}>End emergency mode</Button></div>
          ) : null}
        </div>
      ) : can("emergency.switch") ? (
        <form onSubmit={submit} className="flex flex-col gap-4">
          <p className="font-medium">The emergency mode is off.</p>
          <Field label="Why is it needed?" hint="All staff see this in game and in the Console.">
            <TextArea value={justification} onChange={(event) => setJustification(event.target.value)} required />
          </Field>
          <div>
            <Button variant="danger" type="submit" pending={enable.isPending} disabled={!justification.trim()}>
              Switch on for 24 hours
            </Button>
          </div>
        </form>
      ) : (
        <p className="font-medium">The emergency mode is off.</p>
      )}
      {failure ? <ErrorNote error={failure} /> : null}
    </div>
  );
}
