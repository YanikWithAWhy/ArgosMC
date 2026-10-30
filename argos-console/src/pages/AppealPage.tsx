import { useMutation, useQuery } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { get, post } from "../api/client";
import type { AppealLookup, AppealState } from "../api/types";
import { ArgosMark } from "../layout/ArgosMark";
import { formatDateTime } from "../lib/format";
import { AppealProgress } from "../ui/AppealProgress";
import { ErrorNote, Loading } from "../ui/bits";
import { Button } from "../ui/Button";
import { Field, Input, TextArea } from "../ui/Field";

const MIN_TEXT = 20;
const MAX_TEXT = 2000;

const TYPE_NAMES: Record<string, string> = {
  BAN: "Ban", IP_BAN: "IP ban", MUTE: "Mute", SECURITY_BAN: "Security ban", WARN: "Warning", KICK: "Kick",
};

/**
 * The public appeal page: a banned or muted player gives their name and the ID from the ban screen. With no appeal
 * yet, they write one; with one, they see whether the staff answered. No login.
 */
export default function AppealPage() {
  const page = useQuery({ queryKey: ["appeal-page"], queryFn: () => get<{ enabled: boolean }>("/appeal") });
  return (
    <div className="flex min-h-dvh flex-col items-center bg-bg px-4 py-12">
      <div className="flex w-full max-w-lg flex-col gap-8">
        <div className="flex items-center gap-2.5">
          <ArgosMark className="size-9" />
          <span translate="no" className="wide text-[1.25rem] font-semibold tracking-tight">Argos</span>
        </div>
        <div className="flex flex-col gap-2">
          <h1 className="text-[1.5rem]">Appeal a ban or mute</h1>
          <p className="text-ink-2">
            If you think your punishment was wrong, tell the staff why. Every ban or mute can be appealed once; come
            back here with the same name and ID to read their answer.
          </p>
        </div>
        {page.isPending ? <Loading /> : page.isError ? <ErrorNote error={page.error} /> : !page.data.enabled ? (
          <p className="rounded-lg border border-line bg-surface p-4 text-ink-2">
            This network does not take appeals here. Ask the staff where to appeal.
          </p>
        ) : (
          <div className="flex flex-col gap-5 rounded-lg border border-line bg-surface p-5">
            <Appeal />
          </div>
        )}
      </div>
    </div>
  );
}

function Appeal() {
  const [name, setName] = useState("");
  const [banId, setBanId] = useState("");
  const id = () => Number(banId.trim().replace(/^#/, ""));
  const lookup = useMutation({ mutationFn: () => post<AppealLookup>("/appeal/lookup", { name, banId: id() }) });
  function onSubmit(event: FormEvent) {
    event.preventDefault();
    lookup.mutate();
  }
  if (lookup.isSuccess) {
    return <Found found={lookup.data} name={name} onBack={() => lookup.reset()} />;
  }
  return (
    <form onSubmit={onSubmit} className="flex flex-col gap-4">
      <AppealProgress status={null} />
      <div className="grid gap-4 sm:grid-cols-[1fr_9rem]">
        <Field label="Your Minecraft name">
          <Input value={name} onChange={(event) => setName(event.target.value)} autoComplete="username" maxLength={16}
            required spellCheck={false} autoFocus />
        </Field>
        <Field label="Punishment ID" hint="From the ban screen">
          <Input value={banId} onChange={(event) => setBanId(event.target.value)} inputMode="numeric" placeholder="#1234"
            pattern="\s*#?[0-9]+\s*" required />
        </Field>
      </div>
      {lookup.isError ? <ErrorNote error={lookup.error} /> : null}
      <div><Button type="submit" variant="primary" pending={lookup.isPending}>Continue</Button></div>
    </form>
  );
}

function Found({ found, name, onBack }: { found: AppealLookup; name: string; onBack: () => void }) {
  const [state, setState] = useState<AppealState | null>(found.appeal);
  return (
    <div className="flex flex-col gap-4">
      <AppealProgress status={state?.status ?? null} createdAt={state?.createdAt} decidedAt={state?.decidedAt} />
      <div className="flex flex-col gap-0.5 rounded-md bg-surface-2 px-3 py-2 text-[0.875rem]">
        <span className="font-semibold">
          {TYPE_NAMES[found.type] ?? found.type} #{found.punishmentId}
          {found.reasons.length ? <span className="font-normal text-ink-2">: {found.reasons.join(", ")}</span> : null}
        </span>
        <span className="text-ink-2">{found.endsAt ? `Ends ${formatDateTime(found.endsAt)}` : "Permanent"}</span>
      </div>
      {state ? <Answer state={state} />
        : found.notAppealable ? <p className="text-ink-2">{found.notAppealable}.</p>
          : <Write found={found} name={name} onSent={setState} />}
      <div><Button variant="quiet" size="sm" onClick={onBack}>Another name or ID</Button></div>
    </div>
  );
}

function Write({ found, name, onSent }: { found: AppealLookup; name: string; onSent: (state: AppealState) => void }) {
  const [text, setText] = useState("");
  const submit = useMutation({
    mutationFn: () => post<AppealState>("/appeal/submit", { name, banId: found.punishmentId, text }),
    onSuccess: onSent,
  });
  const length = text.trim().length;
  function onSubmit(event: FormEvent) {
    event.preventDefault();
    submit.mutate();
  }
  return (
    <form onSubmit={onSubmit} className="flex flex-col gap-4">
      <Field label="Why should it be lifted?" hint={`${length} of ${MIN_TEXT} to ${MAX_TEXT} characters`}>
        <TextArea value={text} onChange={(event) => setText(event.target.value)} rows={7} maxLength={MAX_TEXT} required
          autoFocus />
      </Field>
      {submit.isError ? <ErrorNote error={submit.error} /> : null}
      <div>
        <Button type="submit" variant="primary" pending={submit.isPending} disabled={length < MIN_TEXT}>Send appeal</Button>
      </div>
    </form>
  );
}

const STATUS_TEXT = {
  OPEN: "Your appeal was sent. The staff have not answered yet; come back later with the same name and ID.",
  ACCEPTED: "Your appeal was accepted, and the punishment lifted.",
  REJECTED: "Your appeal was turned down.",
} as const;

function Answer({ state }: { state: AppealState }) {
  return (
    <div className="flex flex-col gap-4">
      <div role="status" className={`flex flex-col gap-1.5 rounded-md border p-4 ${state.status === "ACCEPTED"
        ? "border-good bg-good-soft" : state.status === "REJECTED" ? "border-danger bg-danger-soft" : "border-line bg-surface-2"}`}>
        <p className="font-semibold">{STATUS_TEXT[state.status]}</p>
        {state.reply ? <p className="whitespace-pre-line">{state.reply}</p> : null}
      </div>
    </div>
  );
}
