import { useMutation, useQuery } from "@tanstack/react-query";
import { useEffect, useState, type FormEvent } from "react";
import { Link } from "react-router";
import { post } from "../api/client";
import type { SetupDone, SetupStart } from "../api/types";
import { ArgosMark } from "../layout/ArgosMark";
import { BackupCodeList } from "../ui/BackupCodeList";
import { ErrorNote, Loading } from "../ui/bits";
import { Button } from "../ui/Button";
import { CodeInput } from "../ui/CodeInput";
import { Field, Input } from "../ui/Field";

/**
 * The page behind the link from /console setup. The token is in the address after #, which browsers never send
 * to a server, and it is read once and removed from the address bar.
 */
export default function SetupPage() {
  const [token] = useState(() => window.location.hash.slice(1));
  useEffect(() => {
    // Out of the address bar, so it ends up in neither the history nor a screenshot.
    window.history.replaceState(null, "", window.location.pathname);
  }, []);
  const start = useQuery({
    queryKey: ["setup", token],
    queryFn: () => post<SetupStart>("/setup/start", { token }),
    enabled: token !== "",
    retry: false,
    staleTime: Infinity,
  });
  const [done, setDone] = useState<SetupDone | null>(null);

  return (
    <div className="mx-auto flex min-h-dvh w-full max-w-xl flex-col gap-8 px-4 py-10">
      <div className="flex items-center gap-3">
        <ArgosMark className="size-10" />
        <h1>Set up your Console account</h1>
      </div>
      {token === "" ? (
        <ErrorNote>This page needs the link from /console setup. Run the command in game and open the link it gives you.</ErrorNote>
      ) : start.isPending ? (
        <Loading label="Checking your link…" />
      ) : start.isError ? (
        <ErrorNote error={start.error} />
      ) : done ? (
        <Finished done={done} />
      ) : (
        <SetupForm token={token} setup={start.data} onDone={setDone} />
      )}
    </div>
  );
}

function SetupForm({ token, setup, onDone }: { token: string; setup: SetupStart; onDone: (done: SetupDone) => void }) {
  const [password, setPassword] = useState("");
  const [repeat, setRepeat] = useState("");
  const [code, setCode] = useState("");
  const [bootstrap, setBootstrap] = useState("");
  const mismatch = repeat !== "" && repeat !== password;
  const complete = useMutation({
    mutationFn: () => post<SetupDone>("/setup/complete", { token, password, code, bootstrapCode: bootstrap || null }),
    onSuccess: onDone,
  });
  function submit(event: FormEvent) {
    event.preventDefault();
    if (!mismatch) {
      complete.mutate();
    }
  }
  return (
    <form onSubmit={submit} className="flex flex-col gap-8">
      <p className="text-ink-2">
        You are setting up the account of <span className="font-semibold text-ink">{setup.name}</span>,{" "}
        {setup.role}. Logging in will take your password and a code from an authenticator app.
      </p>

      <fieldset className="m-0 flex flex-col gap-4 border-0 p-0">
        <legend className="mb-3 wide text-[1.0625rem] font-semibold">Choose a password</legend>
        <Field label="Password" hint="At least 12 characters, not your Minecraft name. A password manager helps.">
          <Input type="password" autoComplete="new-password" minLength={12} value={password}
            onChange={(event) => setPassword(event.target.value)} required />
        </Field>
        <Field label="Password again" error={mismatch ? "The two passwords differ." : null}>
          <Input type="password" autoComplete="new-password" value={repeat}
            onChange={(event) => setRepeat(event.target.value)} required />
        </Field>
      </fieldset>

      <fieldset className="m-0 flex flex-col gap-4 border-0 p-0">
        <legend className="mb-3 wide text-[1.0625rem] font-semibold">Connect an authenticator app</legend>
        <p className="text-ink-2">
          Scan the code with an app like Aegis, Google Authenticator or 2FAS, or type the key in by hand.
        </p>
        <div className="flex flex-wrap items-center gap-5">
          <QrCode text={setup.otpauthUri} />
          <div className="flex min-w-0 flex-col gap-1">
            <span className="text-[0.8125rem] text-ink-3">Key</span>
            <span className="wide select-all break-all font-semibold tracking-wide">{setup.secret.match(/.{1,4}/g)?.join(" ")}</span>
          </div>
        </div>
        <CodeInput label="Code the app shows now" value={code} onChange={setCode} />
      </fieldset>

      {setup.bootstrapCodeAccepted ? (
        <Field label="Bootstrap code (optional)"
          hint="Only for the first Manager: the code from the Core’s log activates your account without approval.">
          <Input name="bootstrap" value={bootstrap} onChange={(event) => setBootstrap(event.target.value)} autoComplete="off"
            spellCheck={false} />
        </Field>
      ) : null}

      {complete.isError ? <ErrorNote error={complete.error} /> : null}
      <div>
        <Button variant="primary" type="submit" pending={complete.isPending} disabled={mismatch || code.length < 6}>
          Create account
        </Button>
      </div>
    </form>
  );
}

/** Drawn on the device; the key never leaves the browser for a QR service. Loaded only on this page. */
function QrCode({ text }: { text: string }) {
  const [source, setSource] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    void import("qrcode").then((qr) => qr.toDataURL(text, { margin: 1, width: 176, errorCorrectionLevel: "M" }))
      .then((url) => {
        if (!cancelled) {
          setSource(url);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [text]);
  return source ? (
    <img src={source} width={176} height={176} alt="QR code for your authenticator app"
      className="rounded-lg border border-line bg-white p-1" />
  ) : (
    <div className="size-44 animate-pulse rounded-lg bg-surface-2" aria-hidden />
  );
}

function Finished({ done }: { done: SetupDone }) {
  return (
    <div className="flex flex-col gap-6">
      {done.status === "ACTIVE" ? (
        <p>Your account is ready. You can log in now.</p>
      ) : (
        <p>
          Your account is set up and waits for a Manager to approve it. Until then you cannot log in; you will
          not be told separately, so check back later.
        </p>
      )}
      <BackupCodeList codes={done.backupCodes} />
      <div><Link to="/" className="link">Go to the login</Link></div>
    </div>
  );
}
