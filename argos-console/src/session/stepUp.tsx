import { useQueryClient } from "@tanstack/react-query";
import { Fingerprint, ShieldCheck } from "lucide-react";
import { createContext, use, useRef, useState, type FormEvent, type ReactNode } from "react";
import { isApiError, post } from "../api/client";
import type { Me } from "../api/types";
import { getPasskey, isPasskeyCancelled, passkeyAsCode, passkeysSupported, type PasskeyOptions } from "../lib/webauthn";
import { Button } from "../ui/Button";
import { CodeInput } from "../ui/CodeInput";
import { Dialog, DialogActions } from "../ui/Dialog";
import { ME_KEY } from "./session";

/**
 * Runs an action that may need a code. The action receives the code when the Core asks for one with the request
 * itself; it passes it on to {@link post}, {@link put} or {@link del}.
 *
 * @param what what the action does, e.g. "Lock Steve's account", shown above the code
 */
type Guarded = <T>(action: (code?: string) => Promise<T>, what?: string) => Promise<T>;

/** The user closed the code dialog; nothing to report. */
export class StepUpCancelled extends Error {
  constructor() {
    super("Cancelled");
  }
}

export const isStepUpCancelled = (error: unknown) => error instanceof StepUpCancelled;

const StepUpContext = createContext<Guarded | null>(null);

interface Waiting {
  /** "step-up" unlocks sensitive actions for a few minutes; "confirm" sends the code with this one action */
  mode: "step-up" | "confirm";
  what: string | undefined;
  run: (code: string) => Promise<void>;
  resolve: () => void;
  reject: (error: unknown) => void;
}

/** Errors the user fixes in the dialog by entering another code. */
const CODE_ERRORS = ["invalid_code", "throttled"];

/**
 * Sensitive actions need a code. Most need one entered in the last few minutes; locking accounts and changing
 * roles need one every time. Wrap them with {@link useStepUp}: when the Core asks for a code, a dialog asks for
 * it and the action runs again afterwards.
 */
export function StepUpProvider({ children }: { children: ReactNode }) {
  const client = useQueryClient();
  const [waiting, setWaiting] = useState<Waiting | null>(null);
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const current = useRef<Waiting | null>(null);

  function ask(mode: Waiting["mode"], what: string | undefined, run: (code: string) => Promise<void>) {
    return new Promise<void>((resolve, reject) => {
      const entry: Waiting = {
        mode,
        what,
        run: async (value) => {
          await run(value);
          resolve();
        },
        resolve,
        reject,
      };
      current.current = entry;
      setCode("");
      setError(null);
      setWaiting(entry);
    });
  }

  const guarded: Guarded = async <T,>(action: (code?: string) => Promise<T>, what?: string): Promise<T> => {
    try {
      return await action();
    } catch (failure) {
      if (isApiError(failure, "step_up_required")) {
        await ask("step-up", what, async (value) => {
          client.setQueryData(ME_KEY, await post<Me>("/auth/step-up", { code: value }));
        });
        return action();
      }
      if (isApiError(failure, "code_required")) {
        let result: T | undefined;
        await ask("confirm", what, async (value) => {
          result = await action(value);
        });
        return result as T;
      }
      throw failure;
    }
  };

  async function check(value: string) {
    const entry = current.current;
    if (!entry || pending) {
      return;
    }
    setPending(true);
    setError(null);
    try {
      await entry.run(value);
      current.current = null;
      setWaiting(null);
    } catch (failure) {
      if (entry.mode === "step-up" || CODE_ERRORS.some((code) => isApiError(failure, code))) {
        setError(isApiError(failure) ? failure.message : "The code could not be checked");
        setCode("");
      } else {
        // The code was fine, the action itself was refused: the page shows why.
        current.current = null;
        setWaiting(null);
        entry.reject(failure);
      }
    } finally {
      setPending(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    void check(code);
  }

  /** The device's fingerprint, face or PIN instead of a code. */
  async function withPasskey() {
    const entry = current.current;
    if (!entry || pending) {
      return;
    }
    setError(null);
    let options: PasskeyOptions;
    let credential;
    try {
      options = await post<PasskeyOptions>("/auth/step-up/passkey/options");
      credential = await getPasskey(options);
    } catch (failure) {
      if (!isPasskeyCancelled(failure)) {
        setError(isApiError(failure) ? failure.message : "The passkey could not be used");
      }
      return;
    }
    if (entry.mode === "confirm") {
      await check(passkeyAsCode(options.challengeId, credential));
      return;
    }
    setPending(true);
    try {
      client.setQueryData(ME_KEY, await post<Me>("/auth/step-up/passkey", { challengeId: options.challengeId, credential }));
      current.current = null;
      setWaiting(null);
      entry.resolve();
    } catch (failure) {
      setError(isApiError(failure) ? failure.message : "The passkey could not be used");
    } finally {
      setPending(false);
    }
  }

  function cancel() {
    current.current?.reject(new StepUpCancelled());
    current.current = null;
    setWaiting(null);
  }

  return (
    <StepUpContext value={guarded}>
      {children}
      <Dialog open={waiting !== null} onClose={cancel}
        title={<span className="flex items-center gap-2.5">
          <ShieldCheck aria-hidden className="size-5 text-teal" />
          {waiting?.mode === "confirm" ? "Confirm with a code" : "Confirm it’s you"}
        </span>}
        description={waiting?.mode === "confirm"
          ? "Locking accounts and changing roles needs a fresh code every time."
          : "This needs a fresh code. Afterwards, sensitive actions work without one for a few minutes."}>
        <form onSubmit={submit} className="flex flex-col gap-5">
          {waiting?.what ? (
            <p className="rounded-md border border-line bg-surface-2 px-3 py-2 font-medium">{waiting.what}</p>
          ) : null}
          <CodeInput value={code} onChange={(value) => {
            setCode(value);
            setError(null);
          }} onComplete={(value) => void check(value)} error={error} pending={pending} autoFocus allowBackup />
          {passkeysSupported() ? (
            <Button size="sm" variant="quiet" className="w-fit" icon={<Fingerprint aria-hidden className="size-4" />}
              onClick={() => void withPasskey()}>
              Use a passkey instead
            </Button>
          ) : null}
          <DialogActions>
            <Button variant="quiet" onClick={cancel}>Cancel</Button>
            <Button variant="primary" type="submit" pending={pending} disabled={code.length < 6}>Confirm</Button>
          </DialogActions>
        </form>
      </Dialog>
    </StepUpContext>
  );
}

export function useStepUp(): Guarded {
  const guarded = use(StepUpContext);
  if (guarded === null) {
    throw new Error("useStepUp outside of a StepUpProvider");
  }
  return guarded;
}
