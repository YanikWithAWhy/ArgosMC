import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Fingerprint, Gamepad2, KeyRound } from "lucide-react";
import { useState, type FormEvent, type ReactNode } from "react";
import { isApiError, post } from "../api/client";
import type { LoginStart, Me } from "../api/types";
import { ArgosMark } from "../layout/ArgosMark";
import { getPasskey, isPasskeyCancelled, passkeysSupported, type PasskeyOptions } from "../lib/webauthn";
import { ME_KEY } from "../session/session";
import { Button } from "../ui/Button";
import { ErrorNote } from "../ui/bits";
import { CodeInput } from "../ui/CodeInput";
import { Field, Input } from "../ui/Field";

type Step =
  | { kind: "password" }
  | { kind: "code"; challenge: string; inGame: boolean }
  | { kind: "in-game"; challenge: string; number: number };

export function LoginPage() {
  const [step, setStep] = useState<Step>({ kind: "password" });
  return (
    <div className="grid min-h-dvh place-items-center px-4 py-10">
      <div className="flex w-full max-w-[25rem] flex-col gap-8">
        <div className="flex items-center gap-3">
          <ArgosMark className="size-11" />
          <div>
            <h1>Argos Console</h1>
            <p className="text-ink-2">For the staff of this network</p>
          </div>
        </div>
        {step.kind === "password" ? (
          <PasswordStep onDone={(start) => setStep({ kind: "code", challenge: start.challenge, inGame: start.inGameConfirmation })} />
        ) : step.kind === "code" ? (
          <CodeStep challenge={step.challenge} inGame={step.inGame}
            onInGame={(number) => setStep({ kind: "in-game", challenge: step.challenge, number })}
            onRestart={() => setStep({ kind: "password" })} />
        ) : (
          <InGameStep challenge={step.challenge} number={step.number} onRestart={() => setStep({ kind: "password" })} />
        )}
      </div>
    </div>
  );
}

/**
 * After a login the page the login showed up on opens: a link to a case leads to that case, and after logging out
 * that is the dashboard.
 */
function useFinishLogin() {
  const client = useQueryClient();
  return (me: Me) => client.setQueryData(ME_KEY, me);
}

function Panel({ children }: { children: ReactNode }) {
  return <div className="flex flex-col gap-5 rounded-xl border border-line bg-surface p-6">{children}</div>;
}

function PasswordStep({ onDone }: { onDone: (start: LoginStart) => void }) {
  const client = useQueryClient();
  const [passkeyPending, setPasskeyPending] = useState(false);
  const [name, setName] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [pending, setPending] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setPending(true);
    setError(null);
    try {
      onDone(await post<LoginStart>("/auth/login", { name: name.trim(), password }));
    } catch (failure) {
      setError(failure);
    } finally {
      setPending(false);
    }
  }

  /** A passkey replaces password and code: the device checks the fingerprint, face or PIN. */
  async function passkeyLogin() {
    setError(null);
    setPasskeyPending(true);
    try {
      const options = await post<PasskeyOptions>("/auth/passkey/options");
      const credential = await getPasskey(options);
      client.setQueryData(ME_KEY, await post<Me>("/auth/passkey", { challengeId: options.challengeId, credential }));
    } catch (failure) {
      if (!isPasskeyCancelled(failure)) {
        setError(failure);
      }
    } finally {
      setPasskeyPending(false);
    }
  }

  return (
    <Panel>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field label="Minecraft name">
          <Input name="username" value={name} onChange={(event) => setName(event.target.value)} autoComplete="username"
            autoCapitalize="none" spellCheck={false} required autoFocus />
        </Field>
        <Field label="Password">
          <Input name="password" type="password" value={password} onChange={(event) => setPassword(event.target.value)}
            autoComplete="current-password" required />
        </Field>
        {error ? <ErrorNote error={error} /> : null}
        <Button variant="primary" type="submit" pending={pending}>Continue</Button>
        {passkeysSupported() ? (
          <Button pending={passkeyPending} icon={<Fingerprint aria-hidden className="size-4" />}
            onClick={() => void passkeyLogin()}>
            Log in with a passkey
          </Button>
        ) : null}
      </form>
      <p className="text-[0.8125rem] text-ink-3">
        No account yet? Run <span className="font-semibold text-ink-2">/console setup</span> on the server and open
        the link it gives you.
      </p>
    </Panel>
  );
}

function CodeStep({ challenge, inGame, onInGame, onRestart }: {
  challenge: string;
  inGame: boolean;
  onInGame: (number: number) => void;
  onRestart: () => void;
}) {
  const finish = useFinishLogin();
  const [code, setCode] = useState("");
  const [codeError, setCodeError] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [pending, setPending] = useState(false);

  async function check(value: string) {
    if (pending) {
      return;
    }
    setPending(true);
    setError(null);
    setCodeError(null);
    try {
      finish(await post<Me>("/auth/code", { challenge, code: value }));
    } catch (failure) {
      if (isApiError(failure, "unauthenticated")) {
        onRestart();
        return;
      }
      if (isApiError(failure, "invalid_code") || isApiError(failure, "throttled")) {
        setCodeError(failure.message);
        setCode("");
      } else {
        setError(failure);
      }
    } finally {
      setPending(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    void check(code);
  }

  async function confirmInGame() {
    setError(null);
    try {
      onInGame((await post<{ number: number }>("/auth/in-game", { challenge })).number);
    } catch (failure) {
      setError(failure);
    }
  }

  return (
    <Panel>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <CodeInput value={code} onChange={(value) => {
          setCode(value);
          setCodeError(null);
        }} onComplete={(value) => void check(value)} error={codeError} pending={pending} autoFocus allowBackup />
        {error ? <ErrorNote error={error} /> : null}
        <Button variant="primary" type="submit" pending={pending} disabled={code.length < 6}
          icon={<KeyRound aria-hidden className="size-4" />}>
          Log in
        </Button>
      </form>
      {inGame ? (
        <div className="flex flex-col gap-2 border-t border-line pt-4">
          <p className="text-ink-2">You are online on the network. You can confirm the login there instead.</p>
          <Button onClick={confirmInGame} icon={<Gamepad2 aria-hidden className="size-4" />}>Confirm in game</Button>
        </div>
      ) : null}
    </Panel>
  );
}

function InGameStep({ challenge, number, onRestart }: { challenge: string; number: number; onRestart: () => void }) {
  const finish = useFinishLogin();
  const status = useQuery({
    queryKey: ["login-in-game", challenge],
    queryFn: async () => {
      const result = await post<{ done: boolean; me: Me | null }>("/auth/in-game/status", { challenge });
      if (result.done && result.me) {
        finish(result.me);
      }
      return result;
    },
    refetchInterval: 1500,
    retry: false,
  });

  return (
    <Panel>
      <div className="flex flex-col gap-3">
        <p>Type this in the chat in game:</p>
        <p className="wide text-4xl font-semibold text-bronze" aria-live="polite">
          <span className="text-ink-2">/console confirm </span>{number}
        </p>
        <p className="text-ink-2">
          Never type a number someone else gives you. If you did not try to log in, click Not me in the chat.
        </p>
      </div>
      {status.isError ? (
        <>
          <ErrorNote error={status.error} />
          <Button onClick={onRestart}>Start again</Button>
        </>
      ) : (
        <p className="text-[0.8125rem] text-ink-3" aria-live="polite">Waiting for the number in game…</p>
      )}
    </Panel>
  );
}
