import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { post } from "../../api/client";
import type { PunishmentRow } from "../../api/types";
import { formatEnd } from "../../lib/format";
import { ErrorNote, PunishmentTag, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, TextArea } from "../../ui/Field";

const SOURCES: Record<PunishmentRow["source"], string> = {
  CONSOLE: "in the Console",
  INGAME: "in game",
  EMERGENCY: "in game, emergency mode",
  PANOPTES: "by a chat rule",
};

/** Punishments with their reasons, who issued them and how; each can be revoked by whoever may. */
export function PunishmentList({ punishments, showPlayer = false }: { punishments: PunishmentRow[]; showPlayer?: boolean }) {
  const [revoking, setRevoking] = useState<PunishmentRow | null>(null);
  return (
    <>
      <ul className="m-0 flex list-none flex-col gap-3 p-0">
        {punishments.map((punishment) => (
          <li key={punishment.id} className={`flex flex-col gap-1 ${punishment.revokedAt ? "opacity-70" : ""}`}>
            <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
              <PunishmentTag type={punishment.type} />
              {showPlayer ? (
                <Link to={`/players/${punishment.player.id}`} className="font-semibold">{punishment.player.name}</Link>
              ) : null}
              <span className="font-medium">{punishment.reasons.join(", ") || "No catalogue reason"}</span>
              <span className="text-[0.8125rem] text-ink-3">#{punishment.id}</span>
            </div>
            <p className="text-[0.875rem] text-ink-2">
              {punishment.revokedAt ? (
                <>Revoked by {punishment.revokedBy?.name ?? "someone"}, <When at={punishment.revokedAt} />: {punishment.revokeReason}</>
              ) : (
                <>Ends: {formatEnd(punishment.type, punishment.endsAt)}</>
              )}
            </p>
            <p className="text-[0.8125rem] text-ink-3">
              {punishment.issuedBy ? `${punishment.issuedBy.name}${punishment.issuerRole ? ` (${punishment.issuerRole})` : ""}` : punishment.source === "PANOPTES" ? "Panoptes" : "Argos"},{" "}
              {SOURCES[punishment.source] ?? punishment.source}, <When at={punishment.startsAt} />
              {punishment.caseId ? <>, <Link to={`/cases/${punishment.caseId}`} className="link">case #{punishment.caseId}</Link></> : null}
            </p>
            <p className="whitespace-pre-line break-words text-[0.875rem]">{punishment.justification}</p>
            {punishment.mayRevoke ? (
              <div>
                <Button size="sm" variant="quiet" onClick={() => setRevoking(punishment)}>Revoke</Button>
              </div>
            ) : null}
          </li>
        ))}
      </ul>
      <RevokeDialog punishment={revoking} onClose={() => setRevoking(null)} />
    </>
  );
}

/** Revokes a punishment after asking why. Whoever may revoke it is decided by the Core. */
export function RevokeDialog({ punishment, onClose, title, description }: {
  punishment: PunishmentRow | null;
  onClose: () => void;
  title?: string;
  description?: string;
}) {
  const client = useQueryClient();
  const [reason, setReason] = useState("");
  const revoke = useMutation({
    mutationFn: () => post(`/punishments/${punishment?.id}/revoke`, { reason }),
    onSuccess: () => {
      setReason("");
      void client.invalidateQueries();
      onClose();
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    revoke.mutate();
  }
  return (
    <Dialog open={punishment !== null} onClose={onClose} title={title ?? `Revoke punishment #${punishment?.id ?? ""}`}
      description={description ?? "The player is told at once. The punishment stays in the history, marked as revoked."}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Why?">
          <TextArea value={reason} onChange={(event) => setReason(event.target.value)} required autoFocus />
        </Field>
        {revoke.isError ? <ErrorNote error={revoke.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={revoke.isPending} disabled={!reason.trim()}>
            {title ? "Lift" : "Revoke"}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
