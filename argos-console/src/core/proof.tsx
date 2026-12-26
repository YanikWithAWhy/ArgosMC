import { KeyRound } from "lucide-react";
import { createContext, use, useMemo, useRef, useState, type ReactNode } from "react";
import { Button } from "../kit/button";
import { Field, TextInput } from "../kit/field";
import { Modal } from "../kit/overlay";
import { Failure } from "../kit/state";
import type { Me, Passkey } from "./contract";
import { explain, isCoreError, send } from "./http";
import { passkeyProof, passkeysWork, stepUpWithPasskey } from "./passkey";
import { Cancelled, ME, queries, useCore } from "./query";

interface Proof {
  /**
   * Runs a request that needs a confirmation from the last minutes. Asks for one only when the Core says so, then runs
   * the request again.
   */
  recent: <T>(what: string, run: () => Promise<T>) => Promise<T>;
  /** Runs a request that needs its own confirmation every time: access and roles of the staff. */
  always: <T>(what: string, run: (proof: string) => Promise<T>) => Promise<T>;
}

interface Pending {
  /** Counts up, so every question starts with an empty field. */
  id: number;
  what: string;
  kind: "recent" | "always";
  /** Confirms with a code, or with a passkey when there is none. */
  confirm: (code: string | null) => Promise<void>;
  cancel: () => void;
}

const ProofContext = createContext<Proof | null>(null);

export function useProof(): Proof {
  const proof = use(ProofContext);
  if (!proof) {
    throw new Error("Used outside of a login");
  }
  return proof;
}

export function ProofHost({ children }: { children: ReactNode }) {
  const [pending, setPending] = useState<Pending | null>(null);
  const [open, setOpen] = useState(false);

  const proof = useMemo<Proof>(() => {
    const ask = <T,>(kind: Pending["kind"], what: string, attempt: (code: string | null) => Promise<T>) =>
      new Promise<T>((resolve, reject) => {
        setPending((last) => ({
          id: (last?.id ?? 0) + 1,
          kind,
          what,
          confirm: async (code) => {
            try {
              const result = await attempt(code);
              setOpen(false);
              resolve(result);
            } catch (error) {
              // A wrong code can be typed again; anything else is the answer to the request itself.
              if (code === null || isCoreError(error, "invalid_code", "throttled", "unreachable")) {
                throw error;
              }
              setOpen(false);
              reject(error);
            }
          },
          cancel: () => {
            setOpen(false);
            reject(new Cancelled());
          },
        }));
        setOpen(true);
      });

    return {
      recent: async (what, run) => {
        try {
          return await run();
        } catch (error) {
          if (!isCoreError(error, "step_up_required")) {
            throw error;
          }
        }
        await ask("recent", what, async (code) => {
          const me = code === null ? await stepUpWithPasskey() : await send<Me>("/auth/step-up", { code });
          queries.setQueryData(ME, me);
        });
        return run();
      },
      always: (what, run) => ask("always", what, async (code) => run(code ?? await passkeyProof())),
    };
  }, []);

  return (
    <ProofContext value={proof}>
      {children}
      {pending ? <Confirm key={pending.id} pending={pending} open={open} /> : null}
    </ProofContext>
  );
}

function Confirm({ pending, open }: { pending: Pending; open: boolean }) {
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState<"code" | "passkey" | null>(null);
  const [problem, setProblem] = useState<unknown>(null);
  const input = useRef<HTMLDivElement>(null);
  const keys = useCore<Passkey[]>("/account/passkeys", { enabled: open && passkeysWork, fresh: 60 });

  const confirm = async (kind: "code" | "passkey") => {
    if (kind === "code" && !code.trim()) {
      setProblem(new Error("Enter the code first"));
      return;
    }
    setBusy(kind);
    setProblem(null);
    try {
      await pending.confirm(kind === "code" ? code.trim() : null);
      setCode("");
    } catch (error) {
      setProblem(error);
      setCode("");
      input.current?.querySelector("input")?.focus();
    } finally {
      setBusy(null);
    }
  };

  return (
    <Modal
      open={open}
      onClose={pending.cancel}
      onSubmit={() => void confirm("code")}
      title="Confirm it's you"
      description={pending.kind === "always"
        ? `${pending.what}. This needs a new code every time.`
        : `${pending.what}. You will not be asked again for the next few minutes.`}
      footer={(
        <>
          <Button onClick={pending.cancel}>Cancel</Button>
          <Button type="submit" tone="primary" busy={busy === "code"} disabled={busy === "passkey"}>Confirm</Button>
        </>
      )}
    >
      <div className="stack gap-4" ref={input}>
        <Field label="Code from your authenticator app" hint="A backup code works too." error={problem ? explain(problem) : null}>
          <TextInput value={code} onChange={setCode} autoComplete="one-time-code" inputMode="text" autoFocus
            className="code-input" maxLength={32} spellCheck={false} />
        </Field>
        {passkeysWork && keys.data?.length ? (
          <Button icon={KeyRound} busy={busy === "passkey"} disabled={busy === "code"} onClick={() => void confirm("passkey")}>
            Use a passkey instead
          </Button>
        ) : null}
        {keys.isError ? <Failure compact error={keys.error} /> : null}
      </div>
    </Modal>
  );
}
