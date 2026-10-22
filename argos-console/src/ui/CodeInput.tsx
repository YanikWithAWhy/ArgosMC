import { useEffect, useId, useRef, useState } from "react";

const DIGITS = 6;

/**
 * Six boxes for a code from an authenticator app. One real input lies over them, so typing, pasting, the phone's
 * one-time-code suggestion and screen readers work as with any field; the boxes only show what was typed. The
 * sixth digit hands the code to {@link onComplete}, so nobody has to press a button.
 */
export function CodeInput({ value, onChange, onComplete, error, pending = false, autoFocus = false,
  allowBackup = false, label = "Code from your authenticator app" }: {
  value: string;
  onChange: (value: string) => void;
  /** Called once all six digits are there; not for backup codes, which are sent with the form */
  onComplete?: (code: string) => void;
  error?: string | null;
  /** The code is being checked; the boxes wait */
  pending?: boolean;
  autoFocus?: boolean;
  /** Offers a switch to a field for a backup code */
  allowBackup?: boolean;
  label?: string;
}) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const [backup, setBackup] = useState(false);
  const [focused, setFocused] = useState(false);
  const errorId = error ? `${id}-error` : undefined;

  // After a wrong code the field is ready for the next one at once.
  useEffect(() => {
    if (error) {
      input.current?.focus();
    }
  }, [error]);

  function change(raw: string) {
    if (backup) {
      onChange(raw.toUpperCase().replace(/[^A-Z0-9-]/g, "").slice(0, 11));
      return;
    }
    const digits = raw.replace(/\D/g, "").slice(0, DIGITS);
    onChange(digits);
    if (digits.length === DIGITS && digits !== value) {
      onComplete?.(digits);
    }
  }

  function switchMode() {
    setBackup((current) => !current);
    onChange("");
    requestAnimationFrame(() => input.current?.focus());
  }

  const active = Math.min(value.length, DIGITS - 1);
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={id} className="text-[0.8125rem] font-medium text-ink">{backup ? "Backup code" : label}</label>
      {backup ? (
        <input ref={input} id={id} name="backup-code" value={value} onChange={(event) => change(event.target.value)}
          className="field max-w-[16rem] font-mono uppercase tracking-[0.18em]" placeholder="XXXXX-XXXXX"
          autoComplete="off" autoCapitalize="characters" spellCheck={false} aria-invalid={Boolean(error) || undefined}
          aria-describedby={errorId} readOnly={pending} autoFocus />
      ) : (
        // Keyed by the error, so the boxes shake again on every wrong code.
        <div key={error ?? "ok"} className={`code-input ${error ? "code-input-error" : ""} ${pending ? "code-input-pending" : ""}`}>
          <input ref={input} id={id} name="code" value={value} onChange={(event) => change(event.target.value)}
            onFocus={() => setFocused(true)} onBlur={() => setFocused(false)}
            className="code-input-field" inputMode="numeric" pattern="[0-9]*" maxLength={DIGITS}
            autoComplete="one-time-code" spellCheck={false} aria-invalid={Boolean(error) || undefined}
            aria-describedby={errorId} readOnly={pending} autoFocus={autoFocus} />
          <div aria-hidden className="code-input-boxes">
            {Array.from({ length: DIGITS }, (_, index) => (
              <span key={index} className={["code-box",
                index < value.length ? "code-box-filled" : "",
                focused && !pending && index === active && value.length < DIGITS ? "code-box-active" : "",
                index === DIGITS / 2 - 1 ? "code-box-split" : ""].join(" ")}>
                {value[index] ?? ""}
              </span>
            ))}
          </div>
        </div>
      )}
      {error ? <p id={errorId} role="alert" className="text-[0.8125rem] text-danger">{error}</p> : null}
      {allowBackup ? (
        <button type="button" onClick={switchMode} className="link w-fit text-[0.8125rem]">
          {backup ? "Use the authenticator app instead" : "No phone at hand? Use a backup code"}
        </button>
      ) : null}
    </div>
  );
}
