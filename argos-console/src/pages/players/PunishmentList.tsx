import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { post } from "../../api/client";
import type { PunishmentRow } from "../../api/types";
import { formatEnd } from "../../lib/format";
import { ErrorNote, Item, ItemActions, ItemList, Meta, PunishmentTag, TextButton, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, TextArea } from "../../ui/Field";

const SOURCES: Record<PunishmentRow["source"], string> = {
  CONSOLE: "in the Console",
  INGAME: "in game",
  EMERGENCY: "in game, emergency mode",
  PANOPTES: "after a chat rule was broken",
};

/**
 * Punishments with their reasons, who issued them and how; each can be revoked by whoever may. Inside a case, the
 * link back to that same case is left out.
 */
export function PunishmentList({ punishments, showPlayer = false, caseId }: {
  punishments: PunishmentRow[];
  showPlayer?: boolean;
  /** The case these are shown in */
  caseId?: number;
}) {
  const [revoking, setRevoking] = useState<PunishmentRow | null>(null);
  return (
    <>
      <ItemList>
        {punishments.map((punishment) => (
          <Item key={punishment.id} muted={Boolean(punishment.revokedAt)}>
            <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
              <PunishmentTag type={punishment.type} />
              {showPlayer ? (
                <Link to={`/players/${punishment.player.id}`} className="font-semibold">{punishment.player.name}</Link>
              ) : null}
              <span className="font-medium">{punishment.reasons.join(", ") || "No reason from the list"}</span>
              <span className="text-[0.8125rem] text-ink-3">#{punishment.id}</span>
            </div>
            <p className="text-ink-2">
              {punishment.revokedAt ? (
                <>Revoked by {punishment.revokedBy?.name ?? "someone"}, <When at={punishment.revokedAt} />: {punishment.revokeReason}</>
              ) : (
                <>Ends: {formatEnd(punishment.type, punishment.endsAt)}</>
              )}
            </p>
            {punishment.justification ? (
              <p className="whitespace-pre-line break-words">{punishment.justification}</p>
            ) : null}
            <Meta>
              {punishment.issuedBy ? `${punishment.issuedBy.name}${punishment.issuerRole ? ` (${punishment.issuerRole})` : ""}` : punishment.source === "PANOPTES" ? "Panoptes (chat filter)" : "Argos"},{" "}
              {SOURCES[punishment.source] ?? punishment.source}, <When at={punishment.startsAt} />
              {punishment.caseId && punishment.caseId !== caseId ? (
                <>, <Link to={`/cases/${punishment.caseId}`} className="link">case #{punishment.caseId}</Link></>
              ) : null}
            </Meta>
            {punishment.mayRevoke ? (
              <ItemActions>
                <TextButton onClick={() => setRevoking(punishment)}>Revoke</TextButton>
              </ItemActions>
            ) : null}
          </Item>
        ))}
      </ItemList>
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
