import type { UseQueryResult } from "@tanstack/react-query";
import { ExternalLink, ImageUp, Link2, Play, Trash2 } from "lucide-react";
import { useEffect, useRef, useState, type DragEvent } from "react";
import type { Evidence as Item } from "../../core/contract";
import { explain, readPicture, remove, send } from "../../core/http";
import { useAction } from "../../core/query";
import { useSession } from "../../core/session";
import { Ago } from "../../core/time";
import { useAsk } from "../../kit/ask";
import { Button, IconButton } from "../../kit/button";
import { Field, TextInput } from "../../kit/field";
import { Who } from "../../kit/marks";
import { AnimatePresence, m, settle } from "../../kit/motion";
import { Modal } from "../../kit/overlay";
import { Empty, Loaded } from "../../kit/state";
import { notify } from "../../kit/toast";

const TYPES = ["image/png", "image/jpeg", "image/gif"];
const MOST = 10 * 1024 * 1024;

export function Evidence({ caseId, open, query }: { caseId: number; open: boolean; query: UseQueryResult<Item[]> }) {
  const { may } = useSession();
  const [adding, setAdding] = useState<{ kind: "link" } | { kind: "picture"; file: File } | null>(null);
  const [over, setOver] = useState(false);
  const picker = useRef<HTMLInputElement>(null);
  const mayAdd = open && may("evidence.add");
  const choose = (file: File | undefined) => {
    if (!file) {
      return;
    }
    if (!TYPES.includes(file.type)) {
      notify.failed(new Error("Only PNG, JPEG and GIF pictures can be added. For videos, add a link."));
    } else if (file.size > MOST) {
      notify.failed(new Error("Pictures can have up to 10 MB."));
    } else {
      setAdding({ kind: "picture", file });
    }
  };
  const drop = mayAdd ? {
    onDragOver: (event: DragEvent) => { event.preventDefault(); setOver(true); },
    onDragLeave: () => setOver(false),
    onDrop: (event: DragEvent) => { event.preventDefault(); setOver(false); choose(event.dataTransfer.files[0]); },
  } : {};
  return (
    <div className="stack gap-4 drop" data-over={over || undefined} {...drop}>
      {mayAdd ? (
        <div className="line">
          <Button icon={ImageUp} onClick={() => picker.current?.click()}>Add picture</Button>
          <Button icon={Link2} onClick={() => setAdding({ kind: "link" })}>Add clip link</Button>
          <span className="muted small wide-only">or drop a picture here</span>
          <input ref={picker} type="file" accept={TYPES.join(",")} hidden onChange={(event) => { choose(event.target.files?.[0]); event.target.value = ""; }} />
        </div>
      ) : null}
      <Loaded query={query} lines={4}>
        {(items) => items.length ? (
          <ul className="evidence">
            <AnimatePresence initial={false}>
              {items.map((item) => (
                <m.li key={item.id} layout="position" initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }}
                  exit={{ opacity: 0, scale: 0.97 }} transition={settle}>
                  <Piece item={item} caseId={caseId} open={open} />
                </m.li>
              ))}
            </AnimatePresence>
          </ul>
        ) : <Empty title="No evidence yet">{mayAdd ? "Screenshots and clips stay with the case, so the verdict can be checked later." : "Nobody added pictures or clips to this case."}</Empty>}
      </Loaded>
      <AddEvidence key={adding ? adding.kind : "none"} caseId={caseId} adding={adding} onClose={() => setAdding(null)} />
    </div>
  );
}

const PROVIDER = { youtube: "YouTube", streamable: "Streamable", twitch: "Twitch", medal: "Medal" };

function frameOf({ provider, videoId }: Item): string | null {
  if (!videoId) {
    return null;
  }
  const id = encodeURIComponent(videoId);
  switch (provider) {
    case "youtube": return `https://www.youtube-nocookie.com/embed/${id}?autoplay=1`;
    case "streamable": return `https://streamable.com/e/${id}?autoplay=1`;
    case "twitch": return `https://clips.twitch.tv/embed?clip=${id}&parent=${window.location.hostname}&autoplay=true`;
    default: return null;
  }
}

function Piece({ item, caseId, open }: { item: Item; caseId: number; open: boolean }) {
  const ask = useAsk();
  const [playing, setPlaying] = useState(false);
  const drop = useAction(async () => {
    await ask({ title: "Remove this evidence?", body: "It is deleted for good. The history keeps that it was there.", action: "Remove", danger: true });
    return remove(`/cases/${caseId}/evidence/${item.id}`);
  }, { done: "Evidence removed", refresh: [`/cases/${caseId}`] });
  const frame = frameOf(item);
  const provider = item.provider ? PROVIDER[item.provider] : "Link";
  return (
    <figure className="piece">
      {item.kind === "IMAGE" ? <Picture item={item} caseId={caseId} /> : playing && frame ? (
        <iframe src={frame} title={item.caption ?? `${provider} clip`} className="piece-frame" allow="autoplay; fullscreen"
          sandbox="allow-scripts allow-same-origin allow-presentation" referrerPolicy="strict-origin-when-cross-origin" />
      ) : (
        <div className="piece-clip">
          <span className="strong">{provider} clip</span>
          {frame ? <Button small icon={Play} onClick={() => setPlaying(true)}>Play here</Button> : null}
          {item.url ? <a href={item.url} target="_blank" rel="noreferrer noopener" className="btn btn-plain btn-small"><ExternalLink size={15} aria-hidden />Open at {provider}</a> : null}
        </div>
      )}
      <figcaption className="row">
        <span className="grow">
          {item.caption ? <span className="break">{item.caption}</span> : null}
          <span className="small muted piece-by"><Who person={item.addedBy} />, <Ago at={item.addedAt} /></span>
        </span>
        {open && item.mayDelete ? <IconButton label="Remove evidence" icon={Trash2} busy={drop.isPending} onClick={() => drop.mutate()} /> : null}
      </figcaption>
    </figure>
  );
}

function Picture({ item, caseId }: { item: Item; caseId: number }) {
  const [url, setUrl] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const [large, setLarge] = useState(false);
  useEffect(() => {
    let mine: string | null = null;
    let left = false;
    readPicture(`/cases/${caseId}/evidence/${item.id}/image`).then((blob) => {
      if (!left) {
        mine = URL.createObjectURL(blob);
        setUrl(mine);
      }
    }, (error: unknown) => !left && setProblem(explain(error)));
    return () => {
      left = true;
      if (mine) {
        URL.revokeObjectURL(mine);
      }
    };
  }, [caseId, item.id]);
  const size = { width: item.width ?? undefined, height: item.height ?? undefined };
  const name = item.caption ?? `Picture added by ${item.addedBy.name}`;
  return (
    <>
      <button type="button" className="piece-picture" aria-label={`Enlarge: ${name}`} disabled={!url} onClick={() => setLarge(true)}>
        {url ? <img src={url} alt={name} {...size} /> : <span className="muted small">{problem ?? "Loading picture…"}</span>}
      </button>
      <Modal wide open={large} onClose={() => setLarge(false)} title={name}>
        {url ? <img src={url} alt={name} {...size} className="piece-large" /> : null}
      </Modal>
    </>
  );
}

function AddEvidence({ caseId, adding, onClose }: {
  caseId: number;
  adding: { kind: "link" } | { kind: "picture"; file: File } | null;
  onClose: () => void;
}) {
  const [url, setUrl] = useState("");
  const [caption, setCaption] = useState("");
  const [problem, setProblem] = useState<string | null>(null);
  const add = useAction(() => {
    if (adding?.kind === "picture") {
      const form = new FormData();
      form.append("file", adding.file);
      form.append("caption", caption.trim());
      return send(`/cases/${caseId}/evidence`, form);
    }
    return send(`/cases/${caseId}/evidence/link`, { url: url.trim(), caption: caption.trim() });
  }, {
    done: "Evidence added", refresh: [`/cases/${caseId}`], then: onClose,
    failed: (error) => { setProblem(explain(error)); return true; },
  });
  const picture = adding?.kind === "picture";
  return (
    <Modal open={adding !== null} onClose={onClose} title={picture ? "Add this picture" : "Add a clip"} description={picture ? adding.file.name : "From YouTube, Streamable, Twitch or Medal."}
      onSubmit={() => {
        if (!picture && !/^https:\/\//i.test(url.trim())) {
          setProblem("Paste the whole link, starting with https://");
        } else {
          setProblem(null);
          add.mutate();
        }
      }}
      footer={<><Button onClick={onClose}>Cancel</Button><Button type="submit" tone="primary" busy={add.isPending}>Add evidence</Button></>}>
      {picture ? null : (
        <Field label="Link" error={problem}><TextInput type="url" value={url} onChange={setUrl} placeholder="https://" autoFocus maxLength={500} /></Field>
      )}
      <Field label="What does it show?" aside="optional" error={picture ? problem : null}>
        <TextInput value={caption} onChange={setCaption} maxLength={200} autoFocus={picture} />
      </Field>
    </Modal>
  );
}
