import { FileUp, Link2, Pencil, RotateCw, Trash2 } from "lucide-react";
import { useRef, useState } from "react";
import type { Panoptes, WordList } from "../../core/contract";
import { change, explain, remove, send } from "../../core/http";
import { useAction } from "../../core/query";
import { Ago } from "../../core/time";
import { plural } from "../../core/words";
import { useAsk } from "../../kit/ask";
import { Button, IconButton } from "../../kit/button";
import { Field, TextArea, TextInput, Toggle } from "../../kit/field";
import { AnimatePresence, m, settle } from "../../kit/motion";
import { Modal, Sheet } from "../../kit/overlay";
import { notify } from "../../kit/toast";
import { keep } from "./rules";

const KIND: Record<WordList["kind"], string> = { OWN: "Your own words", BUILTIN: "Comes with Argos", URL: "From a link, refreshed daily", UPLOAD: "Uploaded" };

export function Lists({ lists, mayManage }: { lists: WordList[]; mayManage: boolean }) {
  const ask = useAsk();
  const file = useRef<HTMLInputElement>(null);
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState(false);
  const own = lists.find(({ kind }) => kind === "OWN");
  const flip = useAction(({ list, enabled }: { list: WordList; enabled: boolean }) => change<Panoptes>(`/panoptes/lists/${list.id}`, { enabled }), { then: keep });
  const refresh = useAction((list: WordList) => send<Panoptes>(`/panoptes/lists/${list.id}/refresh`), {
    then: (next, list) => {
      keep(next);
      const error = next.lists.find(({ id }) => id === list.id)?.error;
      if (error) { notify.failed(new Error(`${list.name}: ${error}`)); } else { notify.done(`${list.name} is up to date`); }
    },
  });
  const drop = useAction(async (list: WordList) => {
    await ask({ title: `Remove ${list.name}?`, body: "Rules no longer find its words.", action: "Remove list", danger: true });
    return remove<Panoptes>(`/panoptes/lists/${list.id}`);
  }, { done: "List removed", then: keep });
  const upload = useAction(async (picked: File) => {
    if (picked.size > 2 * 1024 * 1024) {
      throw new Error("Choose a text file of up to 2 MB.");
    }
    return send<Panoptes>("/panoptes/lists/upload", { name: picked.name.replace(/\.[^.]+$/, ""), text: await picked.text() });
  }, { done: "List added", then: keep });
  return (
    <div className="stack gap-3">
      <div className="line">
        <p className="muted">Rules with “Has a word from the word lists” look into every list that is on.</p>
        {mayManage ? (
          <span className="line end">
            <Button small icon={Link2} onClick={() => setAdding(true)}>Add by link</Button>
            <Button small icon={FileUp} busy={upload.isPending} onClick={() => file.current?.click()}>Upload file</Button>
            <input ref={file} type="file" accept=".txt,.json,.csv,text/plain,application/json" hidden onChange={(event) => { const picked = event.target.files?.[0]; if (picked) { upload.mutate(picked); } event.target.value = ""; }} />
          </span>
        ) : null}
      </div>
      <ul className="entries">
        <AnimatePresence initial={false}>
          {lists.map((list) => (
            <m.li key={list.id} layout="position" exit={{ opacity: 0 }} transition={settle} className="entry">
              <Toggle checked={list.enabled} disabled={!mayManage} onChange={(enabled) => flip.mutate({ list, enabled })} label={<span className="sr-only">{list.name} is on</span>} />
              <div className="grow">
                <p><span className="strong">{list.name}</span>{list.language ? <span className="muted"> {list.language}</span> : null}</p>
                <p className="small muted">{KIND[list.kind]}, {plural(list.size, "word")}{list.fetchedAt ? <>, fetched <Ago at={list.fetchedAt} /></> : null}</p>
                {list.url ? <p className="small muted cut" title={list.url}>{list.url}</p> : null}
                {list.error ? <p className="small tone-critical">{list.error}</p> : null}
              </div>
              {mayManage ? (
                <div className="row gap-1">
                  {list.kind === "OWN" ? <Button small icon={Pencil} onClick={() => setEditing(true)}>Edit words</Button> : null}
                  {list.url ? <IconButton label={`Fetch ${list.name} again`} icon={RotateCw} busy={refresh.isPending && refresh.variables.id === list.id} onClick={() => refresh.mutate(list)} /> : null}
                  {list.kind === "URL" || list.kind === "UPLOAD" ? <IconButton label={`Remove ${list.name}`} icon={Trash2} onClick={() => drop.mutate(list)} /> : null}
                </div>
              ) : null}
            </m.li>
          ))}
        </AnimatePresence>
      </ul>
      <AddLink key={String(adding)} open={adding} onClose={() => setAdding(false)} />
      <Sheet open={editing && own !== undefined} onClose={() => setEditing(false)} title="Your own words" description="One word or phrase per line. Panoptes also finds them with other letters, like h3llo.">
        {own ? <Words key={String(own.words?.length)} list={own} onDone={() => setEditing(false)} /> : null}
      </Sheet>
    </div>
  );
}

function Words({ list, onDone }: { list: WordList; onDone: () => void }) {
  const [text, setText] = useState(list.words?.join("\n") ?? "");
  const words = text.split("\n").map((word) => word.trim()).filter(Boolean);
  const save = useAction(() => change<Panoptes>(`/panoptes/lists/${list.id}`, { words }), { done: "Words saved", then: (next) => { keep(next); onDone(); } });
  return (
    <form className="stack gap-4" onSubmit={(event) => { event.preventDefault(); save.mutate(); }}>
      <Field label="Words" aside={plural(words.length, "word")} error={words.length > 5000 ? "Keep it under 5,000 words" : null}><TextArea value={text} onChange={setText} rows={16} spellCheck={false} className="mono" autoFocus /></Field>
      <div className="line"><Button type="submit" tone="primary" busy={save.isPending} disabled={words.length > 5000}>Save words</Button><Button onClick={onDone}>Cancel</Button></div>
    </form>
  );
}

function AddLink({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [name, setName] = useState("");
  const [url, setUrl] = useState("");
  const [problem, setProblem] = useState<string | null>(null);
  const add = useAction(() => send<Panoptes>("/panoptes/lists", { name: name.trim(), url: url.trim() }), { done: "List added", then: (next) => { keep(next); onClose(); }, failed: (error) => { setProblem(explain(error)); return true; } });
  return (
    <Modal open={open} onClose={onClose} title="Add a list by link" description="A text file with one word per line, or a JSON list. The Core fetches it now and then once a day."
      onSubmit={() => { if (/^https:\/\/\S+$/i.test(url.trim())) { setProblem(null); add.mutate(); } else { setProblem("Paste the whole link, starting with https://"); } }}
      footer={<><Button onClick={onClose}>Cancel</Button><Button type="submit" tone="primary" busy={add.isPending}>Add list</Button></>}>
      <Field label="Link" error={problem}><TextInput type="url" value={url} onChange={setUrl} placeholder="https://" maxLength={500} autoFocus /></Field>
      <Field label="Name" aside="optional"><TextInput value={name} onChange={setName} maxLength={64} /></Field>
    </Modal>
  );
}
