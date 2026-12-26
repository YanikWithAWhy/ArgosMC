import { useEffect, useState, type ReactNode } from "react";
import { explain } from "../../core/http";
import { Button, CopyButton } from "../../kit/button";
import { BackupCodes } from "../../kit/codes";
import { Field, PasswordInput, TextInput, Tick } from "../../kit/field";
import { PASSWORD_HINT, PasswordRules, wrongPassword } from "../../kit/password";

// The three things everyone does for their Console account, from a link of /console setup or in the onboarding.

export function ChoosePassword({ name, password, setPassword, check, next, children }: {
  name: string;
  password: string;
  setPassword: (password: string) => void;
  /** Asks the Core whether the account could have this password. */
  check: (password: string) => Promise<unknown>;
  next: () => void;
  /** More buttons beside "Continue". */
  children?: ReactNode;
}) {
  const [again, setAgain] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [differs, setDiffers] = useState<string | null>(null);
  const submit = async () => {
    const [wrong, other] = wrongPassword(name, password, again);
    setProblem(wrong);
    setDiffers(other);
    if (wrong || other) {
      return;
    }
    setBusy(true);
    try {
      await check(password);
      next();
    } catch (error) {
      setProblem(explain(error));
    } finally {
      setBusy(false);
    }
  };
  return (
    <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); void submit(); }}>
      <input type="text" name="username" autoComplete="username" value={name} readOnly hidden />
      <Field label="New password" hint={PASSWORD_HINT} error={problem}>
        <PasswordInput value={password} onChange={setPassword} autoComplete="new-password" maxLength={256} autoFocus />
      </Field>
      <Field label="Password again" error={differs}>
        <PasswordInput value={again} onChange={setAgain} autoComplete="new-password" maxLength={256} />
      </Field>
      <PasswordRules name={name} password={password} again={again} />
      <div className="line"><Button type="submit" tone="primary" busy={busy}>Continue</Button>{children}</div>
    </form>
  );
}

export function Authenticator({ secret, uri, finish, back, children }: {
  secret: string;
  uri: string;
  finish: (code: string) => Promise<void>;
  back: () => void;
  /** Another field above the code. */
  children?: ReactNode;
}) {
  const [picture, setPicture] = useState<string | null>(null);
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  useEffect(() => {
    let left = false;
    void import("qrcode").then(({ toDataURL }) => toDataURL(uri, { margin: 2, width: 200 }))
      .then((url) => !left && setPicture(url), () => undefined);
    return () => {
      left = true;
    };
  }, [uri]);
  const submit = async () => {
    const digits = code.replace(/\s/g, "");
    if (!/^\d{6}$/.test(digits)) {
      setProblem("Enter the 6 digits your app shows");
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      await finish(digits);
    } catch (error) {
      setProblem(explain(error));
      setBusy(false);
    }
  };
  return (
    <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); void submit(); }}>
      <p>Scan this with an authenticator app, then enter the code it shows.</p>
      <div className="qr">
        {picture ? <img src={picture} width={168} height={168} alt="QR code for your authenticator app" /> : <span className="qr-place" />}
        <div className="stack gap-2">
          <span className="small muted">No camera? Type in this key:</span>
          <code className="break">{secret.replace(/(.{4})/g, "$1 ").trim()}</code>
          <div><CopyButton text={secret} label="Copy key" /></div>
        </div>
      </div>
      {children}
      <Field label="Code from the app" error={problem}>
        <TextInput value={code} onChange={setCode} inputMode="numeric" autoComplete="one-time-code" maxLength={7} className="code-input" />
      </Field>
      <div className="line">
        <Button type="submit" tone="primary" busy={busy}>Connect app</Button>
        <Button tone="quiet" onClick={back}>Back</Button>
      </div>
    </form>
  );
}

/** The backup codes, and a promise to have kept them before it goes on. */
export function KeepCodes({ codes, name, next, action, children }: {
  codes: string[];
  name: string;
  next: () => void;
  /** What the button does. */
  action: string;
  children?: ReactNode;
}) {
  const [kept, setKept] = useState(false);
  return (
    <div className="stack gap-5">
      <p>Each code signs you in once when you do not have your phone. They are not shown again.</p>
      <BackupCodes codes={codes} name={name} />
      <Tick checked={kept} onChange={setKept} label="I have put the codes in a safe place" />
      {children}
      <div><Button tone="primary" disabled={!kept} onClick={next}>{action}</Button></div>
    </div>
  );
}
