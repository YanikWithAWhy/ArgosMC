import { useState } from "react";
import type { Portal } from "../../core/contract";
import { explain, send } from "../../core/http";
import { keyOf, portalClosed, queries } from "../../core/query";
import { Button, ButtonLink, CopyButton } from "../../kit/button";
import { Field, TextInput } from "../../kit/field";
import { Scene } from "../access/scene";

const LOOK = "docker compose logs core | grep -i bootstrap | tail -n 1";
const CODE = /[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}/gi;

/** Whoever can read the Core's log runs the Core, so the code from there opens the setup. */
export function Door({ portal }: { portal: Portal }) {
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const submit = async () => {
    if (!code.trim()) {
      setProblem("Enter the code first");
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      queries.setQueryData(keyOf("/onboarding"), await send<Portal>("/onboarding/enter", { code: code.trim() }));
    } catch (error) {
      portalClosed(error);
      setProblem(explain(error));
      setBusy(false);
    }
  };
  return (
    <Scene title="Set up Argos" about="Connect your servers, choose who you are, and settle how your team works.">
      <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); void submit(); }}>
        <Field label="Bootstrap code" error={problem}>
          {/* A whole line copied from the log works too. */}
          <TextInput value={code} onChange={(next) => setCode(next.match(CODE)?.at(-1) ?? next)} className="code-input door-code" autoComplete="off" autoCapitalize="characters"
            spellCheck={false} autoFocus />
        </Field>
        <Button type="submit" tone="primary" busy={busy}>Start setup</Button>
      </form>
      <div className="stack gap-2">
        <p className="soft">Each time the Core starts, it prints a new code between two thick lines at the end of its output. With Docker, this command finds the last one:</p>
        <div className="secret"><code className="grow break">{LOOK}</code><CopyButton small text={LOOK} label="Copy command" /></div>
      </div>
      {portal.first ? null : <div><ButtonLink tone="quiet" to="/">Sign in instead</ButtonLink></div>}
    </Scene>
  );
}
