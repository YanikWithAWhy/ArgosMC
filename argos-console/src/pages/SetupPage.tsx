import { useMutation, useQuery } from "@tanstack/react-query";
import { Check, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type CSSProperties, type FormEvent } from "react";
import { useNavigate } from "react-router";
import { isApiError, post } from "../api/client";
import type { SetupDone, SetupStart } from "../api/types";
import { ArgosMark } from "../layout/ArgosMark";
import { BackupCodeList } from "../ui/BackupCodeList";
import { ErrorNote } from "../ui/bits";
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
  const [welcomed, setWelcomed] = useState(false);

  if (token !== "" && start.isPending) {
    // Nothing until the link is checked, so the welcome page is the first thing that shows.
    return <div aria-busy="true" aria-label="Checking your link" className="min-h-dvh" />;
  }
  if (start.isSuccess && !welcomed) {
    return <Welcome setup={start.data} onStart={() => setWelcomed(true)} />;
  }
  return (
    <div className="mx-auto flex min-h-dvh w-full max-w-xl flex-col gap-8 px-4 py-10">
      <div className="flex items-center gap-3">
        <ArgosMark className="size-10" />
        <h1>Set up your Console account</h1>
      </div>
      {token === "" ? (
        <ErrorNote>This page needs the link from /console setup. Run the command in game and open the link it gives you.</ErrorNote>
      ) : start.isError ? (
        <ErrorNote error={start.error} />
      ) : start.isSuccess ? (
        <SetupForm token={token} setup={start.data} />
      ) : null}
    </div>
  );
}

/**
 * The first page behind the setup link: the mark draws itself line by line, then greets the new staff member.
 */
function Welcome({ setup, onStart }: { setup: SetupStart; onStart: () => void }) {
  return (
    // The text follows once the last of the three feathers is drawn.
    <div style={{ "--after-start": "3450ms" } as CSSProperties} className="mx-auto flex min-h-dvh w-full max-w-md
      flex-col items-center justify-center gap-7 px-4 py-10 text-center">
      <ArgosMark animated fan className="size-44" />
      <div className="after-mark flex flex-col gap-2">
        <h1 className="text-[1.75rem]">Welcome to Argos</h1>
        <p className="text-ink-2">
          You are setting up the Console account of <span className="font-semibold text-ink">{setup.name}</span>,{" "}
          {setup.role}.
        </p>
      </div>
      <div className="after-mark" style={{ "--after-step": 1 } as CSSProperties}>
        <Button variant="primary" onClick={onStart} autoFocus>Get started</Button>
      </div>
    </div>
  );
}

type Step = "password" | "app" | "bootstrap" | "approval";

/**
 * One thing per page: the password, then the authenticator app, then (for the very first Manager) the bootstrap
 * code. The Core looks at the password before the next page, and at everything again at the end.
 */
function SetupForm({ token, setup }: { token: string; setup: SetupStart }) {
  const [done, setDone] = useState<SetupDone | null>(null);
  const steps: { id: Step; label: string }[] = [
    { id: "password", label: "Password" },
    { id: "app", label: "Authenticator app" },
    ...(setup.bootstrapCodeAccepted ? [{ id: "bootstrap" as const, label: "Bootstrap code" }] : []),
    { id: "approval", label: done?.status === "ACTIVE" ? "Ready" : "Approval" },
  ];
  const [step, setStep] = useState<Step>("password");
  const [password, setPassword] = useState("");
  const [repeat, setRepeat] = useState("");
  const [code, setCode] = useState("");
  const [bootstrap, setBootstrap] = useState("");
  const heading = useRef<HTMLHeadingElement>(null);
  const first = useRef(true);
  const index = steps.findIndex((entry) => entry.id === step);
  // The last page with something to fill in sends it all; the approval page after it only reports.
  const last = index === steps.length - 2;
  const complete = useMutation({
    mutationFn: () => post<SetupDone>("/setup/complete", { token, password, code, bootstrapCode: bootstrap || null }),
    onSuccess: (result) => {
      setDone(result);
      setStep("approval");
    },
    onError: (error) => {
      // Back to the page the Core found wrong.
      if (isApiError(error, "invalid_code")) {
        setCode("");
        setStep("app");
      } else if (isApiError(error) && /password|characters|guess|name/i.test(error.message)) {
        setStep("password");
      }
    },
  });
  const checkPassword = useMutation({
    mutationFn: () => post("/setup/password", { token, password }),
    onSuccess: () => setStep("app"),
  });
  const passwordReady = passwordRules(password, setup.name).every((rule) => rule.met) && repeat === password;

  // Each later page starts at its heading, also for screen readers; the first starts in the password field.
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    heading.current?.focus();
  }, [step]);

  function next(event: FormEvent) {
    event.preventDefault();
    if ((step === "password" && !passwordReady) || (step === "app" && code.length < 6)) {
      return;
    }
    if (last) {
      complete.mutate();
      return;
    }
    complete.reset();
    if (step === "password") {
      checkPassword.mutate();
    } else {
      setStep(steps[index + 1]!.id);
    }
  }

  return (
    <div className="flex flex-col gap-6">
      <p className="text-ink-2">
        You are setting up the account of <span className="font-semibold text-ink">{setup.name}</span>,{" "}
        {setup.role}. Logging in will take your password and a code from an authenticator app.
      </p>
      <ol aria-label="Steps" className="m-0 flex list-none gap-2 p-0">
        {steps.map((entry, position) => {
          // An account the bootstrap code activated has nothing left to wait for.
          const state = position < index || (done?.status === "ACTIVE" && entry.id === "approval") ? "done"
            : position === index ? "current" : "next";
          return (
            <li key={entry.id} aria-current={state === "current" ? "step" : undefined}
              className="flex min-w-0 flex-1 flex-col gap-1.5">
              <span aria-hidden className={`h-1 rounded-full transition-colors duration-300 ${state === "next"
                ? "bg-line" : "bg-teal"}`} />
              <span className={`flex items-center gap-1.5 text-[0.8125rem] ${state === "next" ? "text-ink-3"
                : "font-medium text-ink"}`}>
                {state === "done" ? <Check aria-hidden className="size-3.5 text-teal" strokeWidth={3} />
                  : <span>{position + 1}</span>}
                <span className="truncate">{entry.label}</span>
                {state === "done" ? <span className="sr-only">, done</span> : null}
              </span>
            </li>
          );
        })}
      </ol>

      {step === "approval" && done ? (
        <div className="step-in flex flex-col gap-5">
          <h2 ref={heading} tabIndex={-1} className="outline-none">
            {done.status === "ACTIVE" ? "Your account is ready" : "Waiting for a Manager"}
          </h2>
          <Finished done={done} />
        </div>
      ) : (
        <form key={step} onSubmit={next} className="step-in flex flex-col gap-5">
          {step === "password" ? (
            <>
              <h2 ref={heading} tabIndex={-1} className="outline-none">Choose a password</h2>
              <PasswordFields name={setup.name} password={password} repeat={repeat} onRepeat={setRepeat}
                onPassword={(value) => {
                  setPassword(value);
                  checkPassword.reset();
                }} />
              {checkPassword.isError ? <ErrorNote error={checkPassword.error} /> : null}
            </>
          ) : step === "app" ? (
            <>
              <h2 ref={heading} tabIndex={-1} className="outline-none">Connect an authenticator app</h2>
              <p className="text-ink-2">
                Scan the code with an app like Aegis, Google Authenticator or 2FAS, or type the key in by hand. Then
                enter the code the app shows.
              </p>
              <div className="flex flex-wrap items-center gap-5">
                <QrCode text={setup.otpauthUri} />
                <div className="flex min-w-0 flex-col gap-1">
                  <span className="text-[0.8125rem] text-ink-3">Key</span>
                  <span className="wide select-all break-all font-semibold tracking-wide">
                    {setup.secret.match(/.{1,4}/g)?.join(" ")}
                  </span>
                </div>
              </div>
              <CodeInput label="Code the app shows now" value={code} onChange={setCode}
                error={isApiError(complete.error, "invalid_code") ? complete.error.message : null} />
            </>
          ) : (
            <>
              <h2 ref={heading} tabIndex={-1} className="outline-none">Bootstrap code</h2>
              <p className="text-ink-2">
                Only for the first Manager of this network. The code from the Core’s log activates your account right
                away. Everyone else leaves this empty and waits for a Manager to approve the account.
              </p>
              <Field label="Bootstrap code (optional)">
                <Input name="bootstrap" value={bootstrap} onChange={(event) => setBootstrap(event.target.value)}
                  autoComplete="off" spellCheck={false} />
              </Field>
            </>
          )}

          {complete.isError && !isApiError(complete.error, "invalid_code") ? <ErrorNote error={complete.error} /> : null}
          <div className="flex flex-wrap items-center gap-2 pt-1">
            <Button variant="primary" type="submit" pending={complete.isPending || checkPassword.isPending}
              disabled={(step === "password" && !passwordReady) || (step === "app" && code.length < 6)}>
              {last ? "Create account" : "Continue"}
            </Button>
            {index > 0 ? (
              <Button variant="quiet" onClick={() => setStep(steps[index - 1]!.id)}>Back</Button>
            ) : null}
          </div>
        </form>
      )}
    </div>
  );
}

/** The rules that can be told while typing. Whether a password is easy to guess, only the Core knows. */
function passwordRules(password: string, name: string) {
  const lower = password.toLowerCase();
  return [
    { label: "At least 12 characters", met: password.length >= 12 && password.length <= 256 },
    { label: "Not your Minecraft name", met: password !== "" && !lower.includes(name.toLowerCase()) },
  ];
}

/**
 * The rules stand under the password. Each is ticked off and struck through the moment it is met; leaving the field
 * marks the ones still missing, so it is clear at a glance what is left.
 */
function PasswordFields({ name, password, repeat, onPassword, onRepeat }: {
  name: string;
  password: string;
  repeat: string;
  onPassword: (value: string) => void;
  onRepeat: (value: string) => void;
}) {
  const [left, setLeft] = useState(false);
  const [repeatLeft, setRepeatLeft] = useState(false);
  const rules = passwordRules(password, name);
  const mismatch = repeat !== "" && repeat !== password && (repeatLeft || repeat.length >= password.length);
  const rulesId = useId();
  return (
    <>
      <div className="flex flex-col gap-2">
        <Field label="Password">
          <Input type="password" autoComplete="new-password" value={password} aria-describedby={rulesId}
            onChange={(event) => onPassword(event.target.value)} onFocus={() => setLeft(false)}
            onBlur={() => setLeft(password !== "")} required autoFocus />
        </Field>
        <ul id={rulesId} aria-label="The password needs" className="m-0 flex list-none flex-col gap-1 p-0">
          {rules.map((rule) => (
            <li key={rule.label} className={`rule ${rule.met ? "rule-met" : ""} ${left ? "rule-settled" : ""}`}>
              <span aria-hidden className="rule-mark">
                {rule.met ? <Check className="size-3" strokeWidth={3.5} />
                  : left ? <X className="size-3" strokeWidth={3.5} /> : null}
              </span>
              <span className="rule-text">{rule.label}</span>
              <span className="sr-only">{rule.met ? ", done" : ", not yet"}</span>
            </li>
          ))}
        </ul>
      </div>
      <Field label="Password again" error={mismatch ? "The two passwords differ." : null}>
        <Input type="password" autoComplete="new-password" value={repeat}
          onChange={(event) => onRepeat(event.target.value)} onBlur={() => setRepeatLeft(true)} required />
      </Field>
      <p className="text-[0.8125rem] text-ink-3">
        A common word with a year behind it is too easy to guess. Take a few unrelated words, or let a password manager
        make one up and remember it for you.
      </p>
    </>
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
  const navigate = useNavigate();
  return (
    <div className="flex flex-col gap-6">
      {done.status === "ACTIVE" ? (
        <p className="text-ink-2">The bootstrap code activated your account. You can log in now.</p>
      ) : (
        <p className="text-ink-2">
          Your account is set up and waiting for a Manager to approve it. You cannot log in until then, and you will not
          get a message, so check back later.
        </p>
      )}
      <BackupCodeList codes={done.backupCodes} />
      <div>
        <Button variant="primary" onClick={() => navigate("/")}>Go to the login</Button>
      </div>
    </div>
  );
}
