import { Pencil, Plus, Send, Trash2 } from "lucide-react";
import { useState } from "react";
import type { Notifications, Webhook } from "../core/contract";
import { change, remove, send } from "../core/http";
import { useProof } from "../core/proof";
import { useAction, useCore } from "../core/query";
import { Ago } from "../core/time";
import { names, plural } from "../core/words";
import { useAsk } from "../kit/ask";
import { Button, IconButton } from "../kit/button";
import { Page, Panel, Tag } from "../kit/data";
import { Field, TextInput, Tick, Toggle } from "../kit/field";
import { AnimatePresence, m, settle } from "../kit/motion";
import { Sheet } from "../kit/overlay";
import { Empty, Loaded, Note } from "../kit/state";
import { notify } from "../kit/toast";

export function Discord() {
  const query = useCore<Notifications>("/notifications");
  const [editing, setEditing] = useState<Webhook | "new" | null>(null);
  const [open, setOpen] = useState(false);
  const edit = (which: Webhook | "new") => { setEditing(which); setOpen(true); };
  return (
    <Page title="Discord" tab="Discord" about="Argos can post to your Discord channels when something needs your team."
      actions={<Button tone="primary" icon={Plus} onClick={() => edit("new")}>Add channel</Button>}>
      <Panel flush>
        <Loaded query={query} lines={5}>
          {({ webhooks, events }) => webhooks.length ? (
            <ul className="entries">
              <AnimatePresence initial={false}>
                {webhooks.map((hook) => (
                  <m.li key={hook.id} layout="position" exit={{ opacity: 0 }} transition={settle} className="entry">
                    <Channel hook={hook} labels={hook.events.map((key) => events.find((one) => one.key === key)?.label ?? key)} onEdit={() => edit(hook)} />
                  </m.li>
                ))}
              </AnimatePresence>
            </ul>
          ) : (
            <Empty title="No channel yet">
              In Discord, open the channel's settings, then Integrations, Webhooks, New Webhook, and copy its URL.
            </Empty>
          )}
        </Loaded>
      </Panel>
      <Sheet open={open} onClose={() => setOpen(false)} title={editing === "new" ? "Add a channel" : `Change ${editing?.name ?? ""}`}>
        {editing && query.data ? <Editor key={editing === "new" ? "new" : editing.id} hook={editing === "new" ? null : editing} events={query.data.events} onDone={() => setOpen(false)} /> : null}
      </Sheet>
    </Page>
  );
}

function Channel({ hook, labels, onEdit }: { hook: Webhook; labels: string[]; onEdit: () => void }) {
  const { recent } = useProof();
  const ask = useAsk();
  const test = useAction(() => send<{ sent: boolean; error: string | null }>(`/notifications/${hook.id}/test`), {
    refresh: ["/notifications"],
    then: ({ sent, error }) => sent ? notify.done(`Test message sent to ${hook.name}`) : notify.failed(new Error(error ?? "Discord did not take the message.")),
  });
  const drop = useAction(async () => {
    await ask({ title: `Remove ${hook.name}?`, body: "Argos stops posting there. The webhook in Discord stays until you delete it.", action: "Remove channel", danger: true });
    return recent("Remove a Discord channel", () => remove(`/notifications/${hook.id}`));
  }, { done: "Channel removed", refresh: ["/notifications"] });
  return (
    <>
      <div className="grow stack gap-1">
        <p className="line"><span className="strong">{hook.name}</span>{hook.enabled ? null : <Tag>Paused</Tag>}<span className="muted small mono">{hook.urlHint}</span></p>
        <p className="soft">{labels.length ? names(labels, 8) : "Posts nothing"}</p>
        {hook.lastError ? <p className="tone-critical small">Last message failed: {hook.lastError}</p>
          : <p className="muted small">{hook.lastSentAt ? <>Last message <Ago at={hook.lastSentAt} /></> : "Nothing sent yet"}</p>}
      </div>
      <div className="row gap-1">
        <Button small icon={Send} busy={test.isPending} onClick={() => test.mutate()}>Test</Button>
        <IconButton label={`Change ${hook.name}`} icon={Pencil} onClick={onEdit} />
        <IconButton label={`Remove ${hook.name}`} icon={Trash2} busy={drop.isPending} onClick={() => drop.mutate()} />
      </div>
    </>
  );
}

function Editor({ hook, events, onDone }: { hook: Webhook | null; events: Notifications["events"]; onDone: () => void }) {
  const { recent } = useProof();
  const [name, setName] = useState(hook?.name ?? "");
  const [url, setUrl] = useState("");
  const [enabled, setEnabled] = useState(hook?.enabled ?? true);
  const [chosen, setChosen] = useState<ReadonlySet<string>>(new Set(hook ? hook.events : events.map(({ key }) => key)));
  const [tried, setTried] = useState(false);
  const urlWrong = url.trim() ? !/^https:\/\/([a-z]+\.)?discord(app)?\.com\/api\/webhooks\//i.test(url.trim()) : !hook;
  const save = useAction(() => {
    const body = { name: name.trim(), url: url.trim(), events: [...chosen], enabled };
    return recent(hook ? "Change a Discord channel" : "Add a Discord channel", () => hook ? change(`/notifications/${hook.id}`, body) : send("/notifications", body));
  }, { done: hook ? "Channel saved" : "Channel added", refresh: ["/notifications"], then: onDone });
  return (
    <form className="stack gap-5" noValidate onSubmit={(event) => {
      event.preventDefault();
      setTried(true);
      if (name.trim() && !urlWrong && chosen.size) {
        save.mutate();
      }
    }}>
      <Field label="Name" error={tried && !name.trim() ? "Give it a name" : null}><TextInput value={name} onChange={setName} maxLength={64} placeholder="Staff alerts" autoFocus={!hook} /></Field>
      <Field label="Webhook URL" hint={hook ? `Leave it empty to keep ${hook.urlHint}.` : "Whoever has this URL can post in the channel, so Argos keeps it encrypted and never shows it again."}
        error={tried && urlWrong ? "Paste the whole webhook URL from Discord" : null}>
        <TextInput type="url" value={url} onChange={setUrl} placeholder="https://discord.com/api/webhooks/" autoComplete="off" spellCheck={false} />
      </Field>
      <fieldset className="plain">
        <legend className="field-label">Post when</legend>
        {events.map((one) => (
          <Tick key={one.key} checked={chosen.has(one.key)} label={one.label} hint={one.description} onChange={(on) => {
            const next = new Set(chosen);
            if (on) { next.add(one.key); } else { next.delete(one.key); }
            setChosen(next);
          }} />
        ))}
        {tried && !chosen.size ? <p className="field-error" role="alert">Choose at least one</p> : <p className="sr-only">{plural(chosen.size, "event")} chosen</p>}
      </fieldset>
      {hook ? <Toggle checked={enabled} onChange={setEnabled} label="Active" hint="Switch it off to pause the channel without losing its settings." /> : null}
      {hook?.lastError ? <Note tone="critical">{hook.lastError}</Note> : null}
      <div className="line"><Button type="submit" tone="primary" busy={save.isPending}>{hook ? "Save channel" : "Add channel"}</Button><Button onClick={onDone}>Cancel</Button></div>
    </form>
  );
}
