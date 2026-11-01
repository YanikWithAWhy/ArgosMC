import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { BellRing, Plus, Send, Trash2 } from "lucide-react";
import { useState, type FormEvent } from "react";
import { del, get, post, put } from "../../api/client";
import type { Notifications, NotificationWebhook } from "../../api/types";
import { useSession } from "../../session/session";
import { isStepUpCancelled, useStepUp } from "../../session/stepUp";
import { Empty, ErrorNote, Loading, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input } from "../../ui/Field";
import { Toggle } from "../../ui/Toggle";

const KEY = ["notifications"] as const;

/**
 * Discord webhooks for what staff should know at once. The Core keeps the address secret: once saved, the page only
 * shows which webhook it is.
 */
export default function NotificationsPage() {
  const { can } = useSession();
  const allowed = can("notifications.manage");
  const data = useQuery({ queryKey: KEY, queryFn: () => get<Notifications>("/notifications"), enabled: allowed });
  const [adding, setAdding] = useState(false);
  if (!allowed) {
    return <p className="text-ink-2">Your role does not set up notifications.</p>;
  }
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex max-w-[64ch] flex-col gap-1">
          <h2 className="text-[1.25rem]">Notifications</h2>
          <p className="text-ink-2">
            Argos posts to Discord when a case becomes critical, a player appeals, or a Panoptes rule alerts staff.
            Create a webhook in Discord (Channel settings → Integrations → Webhooks) and paste its URL here. Messages do
            not ping anyone.
          </p>
        </div>
        <Button variant="primary" icon={<Plus aria-hidden className="size-4" />} onClick={() => setAdding(true)}
          disabled={!data.data}>
          Add webhook
        </Button>
      </div>
      {data.isPending ? <Loading /> : data.isError ? <ErrorNote error={data.error} /> : data.data.webhooks.length === 0 ? (
        <Empty title="No webhooks yet">Add a webhook to get critical cases, appeals and Panoptes alerts in a Discord
          channel.</Empty>
      ) : (
        <ul className="m-0 flex list-none flex-col gap-3 p-0">
          {data.data.webhooks.map((webhook) => (
            <WebhookCard key={webhook.id} webhook={webhook} data={data.data} />
          ))}
        </ul>
      )}
      {data.data && adding ? <AddDialog data={data.data} onClose={() => setAdding(false)} /> : null}
    </div>
  );
}

function useChange() {
  const client = useQueryClient();
  const guarded = useStepUp();
  return useMutation({
    mutationFn: (change: () => Promise<Notifications>) => guarded(change),
    onSuccess: (updated) => client.setQueryData(KEY, updated),
  });
}

function WebhookCard({ webhook, data }: { webhook: NotificationWebhook; data: Notifications }) {
  const change = useChange();
  const client = useQueryClient();
  const [deleting, setDeleting] = useState(false);
  const test = useMutation({
    mutationFn: () => post<{ sent: boolean; error: string | null }>(`/notifications/${webhook.id}/test`),
    onSettled: () => client.invalidateQueries({ queryKey: KEY }),
  });

  function save(events: string[], enabled: boolean) {
    change.mutate(() => put<Notifications>(`/notifications/${webhook.id}`, { name: webhook.name, events, enabled }));
  }

  return (
    <li className="flex flex-col gap-3 rounded-lg border border-line bg-surface p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex min-w-0 flex-col gap-0.5">
          <span className="flex items-center gap-2 font-semibold">
            <BellRing aria-hidden className={`size-4 ${webhook.enabled ? "text-teal" : "text-ink-3"}`} />
            {webhook.name}
          </span>
          <span className="text-[0.8125rem] text-ink-3">{webhook.urlHint}</span>
          <span className="text-[0.8125rem] text-ink-3">
            {webhook.lastSentAt ? <>Last message <When at={webhook.lastSentAt} /></> : "Nothing sent yet"}
          </span>
        </div>
        <div className="flex gap-1">
          <Button size="sm" variant="quiet" icon={<Send aria-hidden className="size-3.5" />} pending={test.isPending}
            onClick={() => test.mutate()}>Send test</Button>
          <Button size="sm" variant="quiet" icon={<Trash2 aria-hidden className="size-3.5" />}
            onClick={() => setDeleting(true)}>Delete</Button>
        </div>
      </div>
      {webhook.lastError ? (
        <p role="status" className="rounded-md bg-danger-soft px-3 py-2 text-[0.875rem] text-danger">
          Last attempt failed: {webhook.lastError}
        </p>
      ) : test.data?.sent ? (
        <p role="status" className="rounded-md bg-good-soft px-3 py-2 text-[0.875rem] text-good">
          Test message sent.
        </p>
      ) : null}
      <div className="flex flex-col">
        <Toggle label="Active" hint="While off, the webhook keeps its settings but gets no messages."
          on={webhook.enabled} onChange={(on) => save(webhook.events, on)} />
        {data.events.map((event) => (
          <Toggle key={event.key} label={event.label} hint={event.description}
            on={webhook.events.includes(event.key)}
            onChange={(on) => save(on ? [...webhook.events, event.key] : webhook.events.filter((key) => key !== event.key),
              webhook.enabled)} />
        ))}
      </div>
      {change.isError && !isStepUpCancelled(change.error) ? <ErrorNote error={change.error} /> : null}
      {test.isError ? <ErrorNote error={test.error} /> : null}
      <Dialog open={deleting} onClose={() => setDeleting(false)} title={`Delete the webhook ${webhook.name}?`}
        description="Argos stops posting to this channel. The webhook itself stays in Discord until you delete it there.">
        <DialogActions>
          <Button variant="quiet" onClick={() => setDeleting(false)}>Cancel</Button>
          <Button variant="danger" pending={change.isPending} onClick={() => change.mutate(
            () => del<Notifications>(`/notifications/${webhook.id}`), { onSuccess: () => setDeleting(false) })}>
            Delete webhook
          </Button>
        </DialogActions>
      </Dialog>
    </li>
  );
}

function AddDialog({ data, onClose }: { data: Notifications; onClose: () => void }) {
  const change = useChange();
  const [name, setName] = useState("");
  const [url, setUrl] = useState("");
  const [events, setEvents] = useState<string[]>(data.events.map((event) => event.key));

  function submit(event: FormEvent) {
    event.preventDefault();
    change.mutate(() => post<Notifications>("/notifications", { name, url, events }), { onSuccess: onClose });
  }

  return (
    <Dialog open onClose={onClose} title="Add a Discord webhook"
      description="Anyone with the webhook URL can post to the channel, so Argos stores it encrypted and never shows it again.">
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Name" hint="For you, e.g. the channel.">
          <Input value={name} onChange={(event) => setName(event.target.value)} maxLength={64} required autoFocus
            placeholder="#staff-alerts" />
        </Field>
        <Field label="Webhook URL">
          <Input type="url" value={url} onChange={(event) => setUrl(event.target.value)} required autoComplete="off"
            spellCheck={false} placeholder="https://discord.com/api/webhooks/…" />
        </Field>
        <fieldset className="m-0 flex flex-col border-0 p-0">
          <legend className="mb-1 text-[0.8125rem] font-medium">Post about</legend>
          {data.events.map((event) => (
            <Toggle key={event.key} label={event.label} hint={event.description} on={events.includes(event.key)}
              onChange={(on) => setEvents(on ? [...events, event.key] : events.filter((key) => key !== event.key))} />
          ))}
        </fieldset>
        {change.isError && !isStepUpCancelled(change.error) ? <ErrorNote error={change.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={change.isPending}>Add webhook</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
