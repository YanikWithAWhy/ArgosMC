import { ArrowLeft, Gamepad2, KeyRound } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router";
import type { LoginStart, Me } from "../../core/contract";
import { explain, isCoreError, send } from "../../core/http";
import { passkeysWork, signInWithPasskey } from "../../core/passkey";
import { ME, queries } from "../../core/query";
import { Button, ButtonLink } from "../../kit/button";
import { Field, PasswordInput, TextInput } from "../../kit/field";
import { Swap, m, settle } from "../../kit/motion";
import { Note } from "../../kit/state";
import { setupWaits } from "../onboarding/hint";
import { Scene } from "./scene";

type Step = { kind: "password" } | { kind: "code"; start: LoginStart } | { kind: "game"; start: LoginStart; number: string };

/** Signs in. A Manager who opened the Console itself, and not a page in it, first goes on with an unfinished setup. */
function useEnter() {
  const navigate = useNavigate();
  const { pathname } = useLocation();
  return useCallback(async (me: Me) => {
    const goOn = pathname === "/" && await setupWaits(me);
    queries.setQueryData(ME, me);
    if (goOn) {
      void navigate("/onboarding");
    }
  }, [navigate, pathname]);
}

/** @param setup whether the bootstrap code opens the setup, because no Manager can sign in */
export function Login({ setup }: { setup: boolean }) {
  const [step, setStep] = useState<Step>({ kind: "password" });
  const [name, setName] = useState("");
  const [problem, setProblem] = useState<string | null>(null);

  const back = (message: string | null = null) => {
    setProblem(message);
    setStep({ kind: "password" });
  };
  return (
    <Scene
      title={step.kind === "password" ? "Sign in" : step.kind === "code" ? "Second step" : "Confirm in game"}
      about={step.kind === "password" ? "The Console for the staff of this network." : `Signing in as ${name}.`}
    >
      <Swap id={step.kind} className="stack gap-5">
        {setup && step.kind === "password" ? (
          <Note action={<ButtonLink small to="/onboarding">Set up Argos</ButtonLink>}>No Manager has access yet.</Note>
        ) : null}
        {step.kind === "password" ? (
          <PasswordStep name={name} setName={setName} problem={problem} setProblem={setProblem}
            next={(start) => { setProblem(null); setStep({ kind: "code", start }); }} />
        ) : step.kind === "code" ? (
          <CodeStep start={step.start} back={back} inGame={(number) => setStep({ kind: "game", start: step.start, number })} />
        ) : (
          <GameStep start={step.start} number={step.number} back={back} useCode={() => setStep({ kind: "code", start: step.start })} />
        )}
      </Swap>
    </Scene>
  );
}

function PasswordStep({ name, setName, problem, setProblem, next }: {
  name: string;
  setName: (name: string) => void;
  problem: string | null;
  setProblem: (problem: string | null) => void;
  next: (start: LoginStart) => void;
}) {
  const [password, setPassword] = useState("");
  const [busy, setBusy] = useState<"password" | "passkey" | null>(null);
  const enter = useEnter();

  const run = async (kind: "password" | "passkey") => {
    if (kind === "password" && (!name.trim() || !password)) {
      setProblem("Enter your Minecraft name and your password.");
      return;
    }
    setBusy(kind);
    setProblem(null);
    try {
      if (kind === "passkey") {
        await enter(await signInWithPasskey());
      } else {
        next(await send<LoginStart>("/auth/login", { name: name.trim(), password }));
      }
    } catch (error) {
      setProblem(explain(error));
      setBusy(null);
    }
  };

  return (
    <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); void run("password"); }}>
      {problem ? <div role="alert"><Note tone="critical">{problem}</Note></div> : null}
      <Field label="Minecraft name">
        <TextInput value={name} onChange={setName} name="username" autoComplete="username" autoCapitalize="off" spellCheck={false} autoFocus={!name} maxLength={17} />
      </Field>
      <Field label="Password">
        <PasswordInput value={password} onChange={setPassword} name="password" autoComplete="current-password" autoFocus={Boolean(name)} />
      </Field>
      <Button type="submit" tone="primary" busy={busy === "password"} disabled={busy === "passkey"}>Continue</Button>
      {passkeysWork ? (
        <Button icon={KeyRound} busy={busy === "passkey"} disabled={busy === "password"} onClick={() => void run("passkey")}>
          Sign in with a passkey
        </Button>
      ) : null}
      <p className="small muted">No access yet, or password lost? Run <code>/console setup</code> in game to get a link.</p>
    </form>
  );
}

function CodeStep({ start, back, inGame }: { start: LoginStart; back: (message?: string) => void; inGame: (number: string) => void }) {
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState<"code" | "game" | null>(null);
  const enter = useEnter();
  const [problem, setProblem] = useState<string | null>(null);

  const run = async (kind: "code" | "game", work: () => Promise<void>) => {
    setBusy(kind);
    setProblem(null);
    try {
      await work();
    } catch (error) {
      setBusy(null);
      setCode("");
      // Anything but a wrong code means this login is over and starts again.
      if (isCoreError(error, "invalid_code", "unreachable", "throttled", "cooldown", "invalid_request", "confirm_in_game")) {
        setProblem(explain(error));
      } else {
        back(explain(error));
      }
    }
  };
  const submit = () => {
    if (!code.trim()) {
      setProblem("Enter the code first");
      return;
    }
    void run("code", async () => {
      await enter(await send<Me>("/auth/code", { challenge: start.challenge, code: code.trim() }));
    });
  };

  return (
    <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); submit(); }}>
      <Field label="Code from your authenticator app" hint="Lost your phone? Enter one of your backup codes." error={problem}>
        <TextInput value={code} onChange={setCode} autoComplete="one-time-code" autoFocus className="code-input" maxLength={32} spellCheck={false} />
      </Field>
      <Button type="submit" tone="primary" busy={busy === "code"} disabled={busy === "game"}>Sign in</Button>
      {start.inGameConfirmation ? (
        <Button icon={Gamepad2} busy={busy === "game"} disabled={busy === "code"}
          onClick={() => void run("game", async () => {
            const { number } = await send<{ number: string | number }>("/auth/in-game", { challenge: start.challenge });
            inGame(String(number));
          })}>
          Confirm in game instead
        </Button>
      ) : null}
      <div><Button tone="quiet" icon={ArrowLeft} onClick={() => back()}>Start again</Button></div>
    </form>
  );
}

function GameStep({ start, number, back, useCode }: {
  start: LoginStart;
  number: string;
  back: (message?: string) => void;
  useCode: () => void;
}) {
  const enter = useEnter();
  useEffect(() => {
    let stopped = false;
    let timer: number | undefined;
    const ask = async () => {
      try {
        const { done, me } = await send<{ done: boolean; me: Me | null }>("/auth/in-game/status", { challenge: start.challenge });
        if (!stopped && done && me) {
          await enter(me);
          return;
        }
      } catch (error) {
        if (!stopped && !isCoreError(error, "unreachable")) {
          back(explain(error));
          return;
        }
      }
      if (!stopped) {
        timer = window.setTimeout(() => void ask(), 2000);
      }
    };
    timer = window.setTimeout(() => void ask(), 1500);
    return () => {
      stopped = true;
      window.clearTimeout(timer);
    };
  }, [start.challenge, back, enter]);
  return (
    <div className="stack gap-5">
      <p>Argos asks you in the game chat. Pick this number there:</p>
      <m.p className="game-number" initial={{ scale: 0.9, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} transition={settle}>{number}</m.p>
      <p className="muted" role="status">Waiting for you to confirm. This page goes on by itself.</p>
      <div className="line">
        <Button onClick={useCode}>Use a code instead</Button>
        <Button tone="quiet" icon={ArrowLeft} onClick={() => back()}>Start again</Button>
      </div>
    </div>
  );
}
