import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Navigate, useLocation } from "react-router";
import { del, get, post } from "../api/client";
import type { AccountView } from "../api/types";
import { isStepUpCancelled, useStepUp } from "../session/stepUp";
import { ErrorNote, Loading, Section, When } from "../ui/bits";
import { Button } from "../ui/Button";
import { Field, Input } from "../ui/Field";
import { BackupCodeList } from "../ui/BackupCodeList";
import { Passkeys } from "./Passkeys";

const ACCOUNT_KEY = ["account"] as const;

export default function AccountPage() {
  const account = useQuery({ queryKey: ACCOUNT_KEY, queryFn: () => get<AccountView>("/account") });
  const hash = useLocation().hash;
  // Appearance used to be a section here; old links to it land on its own page.
  if (hash === "#appearance") {
    return <Navigate to="/appearance" replace />;
  }
  if (account.isPending) {
    return <div className="mx-auto w-full max-w-3xl p-6"><Loading /></div>;
  }
  if (account.isError) {
    return <div className="mx-auto w-full max-w-3xl p-6"><ErrorNote error={account.error} /></div>;
  }
  const data = account.data;
  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-10 px-4 pb-16 pt-6">
      <div className="flex flex-col gap-1">
        <h1>Your account</h1>
        <p className="text-ink-2">{data.name}, {data.role}</p>
      </div>
      <PasswordForm />
      <Passkeys />
      <BackupCodes left={data.backupCodesLeft} />
      <Sessions account={data} />
    </div>
  );
}

function PasswordForm() {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const change = useMutation({
    mutationFn: () => post("/account/password", { current, next }),
    onSuccess: () => {
      setCurrent("");
      setNext("");
    },
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    change.mutate();
  }
  return (
    <Section title="Password" id="password">
      <form onSubmit={submit} className="flex max-w-md flex-col gap-4">
        <Field label="Current password">
          <Input type="password" autoComplete="current-password" value={current}
            onChange={(event) => setCurrent(event.target.value)} required />
        </Field>
        <Field label="New password"
          hint="At least 12 characters, hard to guess and without your Minecraft name. Other logins end.">
          <Input type="password" autoComplete="new-password" value={next} minLength={12}
            onChange={(event) => setNext(event.target.value)} required />
        </Field>
        {change.isError ? <ErrorNote error={change.error} /> : null}
        {change.isSuccess ? <p role="status" className="text-good">Password changed. Your other logins have ended.</p> : null}
        <div><Button type="submit" variant="primary" pending={change.isPending}>Change password</Button></div>
      </form>
    </Section>
  );
}

function BackupCodes({ left }: { left: number }) {
  const guarded = useStepUp();
  const client = useQueryClient();
  const [codes, setCodes] = useState<string[] | null>(null);
  const create = useMutation({
    mutationFn: () => guarded(() => post<{ codes: string[] }>("/account/backup-codes")),
    onSuccess: (result) => {
      setCodes(result.codes);
      void client.invalidateQueries({ queryKey: ACCOUNT_KEY });
    },
  });
  return (
    <Section title="Backup codes" id="backup-codes">
      <p className="text-ink-2">
        For when your phone is gone: each code works once instead of a code from the app. {left} of 10 left.
      </p>
      {codes ? <BackupCodeList codes={codes} /> : null}
      {create.isError && !isStepUpCancelled(create.error)
        ? <ErrorNote error={create.error} /> : null}
      <div>
        <Button pending={create.isPending} onClick={() => create.mutate()}>
          {codes ? "Make new codes again" : "Make new codes"}
        </Button>
      </div>
      <p className="text-[0.8125rem] text-ink-3">New codes replace all old ones.</p>
    </Section>
  );
}

function Sessions({ account }: { account: AccountView }) {
  const client = useQueryClient();
  const refresh = () => client.invalidateQueries({ queryKey: ACCOUNT_KEY });
  const endOthers = useMutation({ mutationFn: () => post("/account/sessions/end-others"), onSuccess: refresh });
  const end = useMutation({ mutationFn: (id: string) => del(`/account/sessions/${id}`), onSuccess: refresh });
  return (
    <Section title="Active sessions" id="sessions"
      actions={account.sessions.length > 1 ? (
        <Button size="sm" pending={endOthers.isPending} onClick={() => endOthers.mutate()}>Log out everywhere else</Button>
      ) : null}>
      <ul className="m-0 flex list-none flex-col p-0">
        {account.sessions.map((session) => (
          <li key={session.id} className="flex flex-wrap items-center justify-between gap-2 border-b border-line py-3 last:border-0">
            <div className="flex min-w-0 flex-col">
              <span className="truncate font-medium">{describeAgent(session.userAgent)}{session.current ? " (this browser)" : ""}</span>
              <span className="text-[0.8125rem] text-ink-3">
                Logged in <When at={session.createdAt} />, last active <When at={session.lastSeenAt} />
              </span>
            </div>
            {session.current ? null : (
              <Button size="sm" variant="quiet" onClick={() => end.mutate(session.id)}>Log out</Button>
            )}
          </li>
        ))}
      </ul>
      {endOthers.isError || end.isError ? <ErrorNote error={endOthers.error ?? end.error} /> : null}
    </Section>
  );
}

function describeAgent(agent: string | null): string {
  if (!agent) {
    return "Unknown browser";
  }
  const browser = /Edg\//.test(agent) ? "Edge" : /Firefox\//.test(agent) ? "Firefox" : /Chrome\//.test(agent) ? "Chrome"
    : /Safari\//.test(agent) ? "Safari" : "Browser";
  const system = /Windows/.test(agent) ? "Windows" : /Android/.test(agent) ? "Android" : /iPhone|iPad/.test(agent) ? "iOS"
    : /Mac OS/.test(agent) ? "macOS" : /Linux/.test(agent) ? "Linux" : "";
  return system ? `${browser} on ${system}` : browser;
}
