import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ExternalLink, ImagePlus, Link2, Play, Trash2 } from "lucide-react";
import { useEffect, useState, type FormEvent } from "react";
import { del, get, isApiError, post, upload } from "../../api/client";
import type { Evidence } from "../../api/types";
import { useSession } from "../../session/session";
import { ErrorNote, Loading, Section, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input } from "../../ui/Field";

const PROVIDERS: Record<string, string> = {
  youtube: "YouTube",
  streamable: "Streamable",
  twitch: "Twitch",
  medal: "Medal",
};

const evidenceKey = (caseId: number) => ["cases", "evidence", caseId] as const;

/** Where a clip plays inside the Console; Medal has no player we embed, so it stays a link. */
function embedUrl(item: Evidence): string | null {
  switch (item.provider) {
    case "youtube":
      return `https://www.youtube-nocookie.com/embed/${item.videoId}`;
    case "streamable":
      return `https://streamable.com/e/${item.videoId}`;
    case "twitch":
      return `https://clips.twitch.tv/embed?clip=${item.videoId}&parent=${window.location.hostname}`;
    default:
      return null;
  }
}

/**
 * Screenshots and clips at a case. Pictures are loaded with the Console's header and shown from memory; clips
 * play only after a click, so opening a case contacts no other site.
 */
export function EvidenceSection({ caseId, open }: { caseId: number; open: boolean }) {
  const { can } = useSession();
  const client = useQueryClient();
  const items = useQuery({ queryKey: evidenceKey(caseId), queryFn: () => get<Evidence[]>(`/cases/${caseId}/evidence`) });
  const [adding, setAdding] = useState<"image" | "link" | null>(null);
  const remove = useMutation({
    mutationFn: (id: number) => del<Evidence[]>(`/cases/${caseId}/evidence/${id}`),
    onSuccess: (updated) => client.setQueryData(evidenceKey(caseId), updated),
  });
  const mayAdd = open && can("cases.work");
  const list = items.data ?? [];
  return (
    <Section title={`Screenshots and clips (${list.length})`} id="case-evidence" actions={mayAdd ? (
      <span className="flex gap-1">
        <Button size="sm" variant="quiet" icon={<ImagePlus aria-hidden className="size-4" />}
          onClick={() => setAdding("image")}>Add screenshot</Button>
        <Button size="sm" variant="quiet" icon={<Link2 aria-hidden className="size-4" />}
          onClick={() => setAdding("link")}>Add clip</Button>
      </span>
    ) : undefined}>
      {items.isPending ? <Loading /> : items.isError ? <ErrorNote error={items.error} /> : list.length === 0 ? (
        <p className="text-ink-2">Nothing added yet.{mayAdd ? " Add screenshots or links to clips the reporter sent." : ""}</p>
      ) : (
        <ul className="m-0 grid list-none gap-3 p-0 sm:grid-cols-2">
          {list.map((item) => (
            <li key={item.id} className="flex flex-col gap-2 rounded-lg border border-line bg-surface p-3">
              {item.kind === "IMAGE" ? <Picture caseId={caseId} item={item} /> : <Clip item={item} />}
              {item.caption ? <p className="break-words">{item.caption}</p> : null}
              <p className="flex flex-wrap items-center justify-between gap-2 text-[0.8125rem] text-ink-3">
                <span>{item.addedBy.name}, <When at={item.addedAt} /></span>
                {item.mayDelete ? (
                  <Button size="sm" variant="quiet" icon={<Trash2 aria-hidden className="size-3.5" />}
                    pending={remove.isPending && remove.variables === item.id}
                    onClick={() => remove.mutate(item.id)}>Remove</Button>
                ) : null}
              </p>
            </li>
          ))}
        </ul>
      )}
      {remove.isError ? <ErrorNote error={remove.error} /> : null}
      {adding === "image" ? <AddImage caseId={caseId} onClose={() => setAdding(null)} /> : null}
      {adding === "link" ? <AddLink caseId={caseId} onClose={() => setAdding(null)} /> : null}
    </Section>
  );
}

/** Fetches the picture with the Console's header and shows it from a blob: address. */
function useBlobUrl(path: string): string | null {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    let created: string | null = null;
    let cancelled = false;
    void fetch(`/api${path}`, { headers: { "X-Argos-Console": "1" }, credentials: "same-origin" })
      .then((response) => response.ok ? response.blob() : null)
      .then((blob) => {
        if (blob && !cancelled && (blob.type === "image/png" || blob.type === "image/jpeg")) {
          created = URL.createObjectURL(blob);
          setUrl(created);
        }
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
      if (created) {
        URL.revokeObjectURL(created);
      }
    };
  }, [path]);
  return url;
}

function Picture({ caseId, item }: { caseId: number; item: Evidence }) {
  const url = useBlobUrl(`/cases/${caseId}/evidence/${item.id}/image`);
  const [large, setLarge] = useState(false);
  return (
    <>
      <button type="button" onClick={() => setLarge(true)} disabled={!url}
        className="grid aspect-video w-full place-items-center overflow-hidden rounded-md bg-surface-2"
        aria-label={`Show the screenshot${item.caption ? `: ${item.caption}` : ""} larger`}>
        {url ? <img src={url} alt={item.caption ?? "Screenshot"} className="h-full w-full object-contain" />
          : <span className="text-[0.8125rem] text-ink-3">Loading…</span>}
      </button>
      <Dialog open={large} onClose={() => setLarge(false)} size="wide" title={item.caption ?? "Screenshot"}
        description={item.width && item.height ? `${item.width} × ${item.height} pixels` : undefined}>
        {url ? <img src={url} alt={item.caption ?? "Screenshot"} className="max-h-[70vh] w-full object-contain" /> : null}
        <DialogActions>
          <Button onClick={() => setLarge(false)}>Close</Button>
        </DialogActions>
      </Dialog>
    </>
  );
}

function Clip({ item }: { item: Evidence }) {
  const [playing, setPlaying] = useState(false);
  const embed = embedUrl(item);
  const provider = PROVIDERS[item.provider ?? ""] ?? "Clip";
  return (
    <div className="flex flex-col gap-2">
      {playing && embed ? (
        <iframe src={embed} title={`Clip on ${provider}`} className="aspect-video w-full rounded-md border-0"
          sandbox="allow-scripts allow-same-origin allow-presentation" allow="fullscreen; picture-in-picture"
          referrerPolicy="no-referrer" loading="lazy" />
      ) : (
        <div className="flex aspect-video w-full flex-col items-center justify-center gap-2 rounded-md bg-surface-2 p-3
          text-center">
          <span className="font-medium">Clip on {provider}</span>
          {embed ? (
            <Button size="sm" variant="primary" icon={<Play aria-hidden className="size-4" />}
              onClick={() => setPlaying(true)}>Play here</Button>
          ) : null}
          <span className="text-xs text-ink-3">{embed ? `The video loads when you play it, from ${provider}.` : "Opens on the site."}</span>
        </div>
      )}
      <a href={item.url ?? undefined} target="_blank" rel="noopener noreferrer"
        className="link flex w-fit items-center gap-1 text-[0.8125rem]">
        Open on {provider} <ExternalLink aria-hidden className="size-3.5" />
      </a>
    </div>
  );
}

function AddImage({ caseId, onClose }: { caseId: number; onClose: () => void }) {
  const client = useQueryClient();
  const [file, setFile] = useState<File | null>(null);
  const [caption, setCaption] = useState("");
  const save = useMutation({
    mutationFn: () => {
      const form = new FormData();
      form.append("file", file as File);
      if (caption.trim()) {
        form.append("caption", caption.trim());
      }
      return upload<Evidence[]>(`/cases/${caseId}/evidence`, form);
    },
    onSuccess: (updated) => {
      client.setQueryData(evidenceKey(caseId), updated);
      onClose();
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    save.mutate();
  }
  return (
    <Dialog open onClose={onClose} title="Add a screenshot"
      description="PNG, JPEG or GIF, up to 10 MB. Argos saves a clean copy of the image without its metadata.">
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Picture">
          <Input type="file" accept="image/png,image/jpeg,image/gif" required
            onChange={(event) => setFile(event.target.files?.[0] ?? null)} />
        </Field>
        <Field label="Caption" hint="Optional: what it shows.">
          <Input value={caption} onChange={(event) => setCaption(event.target.value)} maxLength={200} />
        </Field>
        {save.isError ? <ErrorNote error={save.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={save.isPending} disabled={!file}>Add screenshot</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}

function AddLink({ caseId, onClose }: { caseId: number; onClose: () => void }) {
  const client = useQueryClient();
  const [url, setUrl] = useState("");
  const [caption, setCaption] = useState("");
  const save = useMutation({
    mutationFn: () => post<Evidence[]>(`/cases/${caseId}/evidence/link`, { url, caption }),
    onSuccess: (updated) => {
      client.setQueryData(evidenceKey(caseId), updated);
      onClose();
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    save.mutate();
  }
  return (
    <Dialog open onClose={onClose} title="Add a clip"
      description="A link to a clip on YouTube, Streamable, Twitch or Medal. Argos only stores the link.">
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Link" error={save.isError && isApiError(save.error, "invalid_request") ? save.error.message : null}>
          <Input type="url" value={url} onChange={(event) => setUrl(event.target.value)} required autoFocus
            placeholder="https://youtu.be/…" autoComplete="off" spellCheck={false} />
        </Field>
        <Field label="Caption" hint="Optional: what to look for, e.g. at 0:42.">
          <Input value={caption} onChange={(event) => setCaption(event.target.value)} maxLength={200} />
        </Field>
        {save.isError && !isApiError(save.error, "invalid_request") ? <ErrorNote error={save.error} /> : null}
        <DialogActions>
          <Button variant="quiet" onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" pending={save.isPending}>Add clip</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
