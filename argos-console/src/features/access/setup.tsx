import { useEffect, useState } from "react";
import { useLocation } from "react-router";
import type { SetupDone, SetupStart } from "../../core/contract";
import { send } from "../../core/http";
import { Left } from "../../core/time";
import { Field, TextInput } from "../../kit/field";
import { Swap } from "../../kit/motion";
import { Failure, Note, Waiting } from "../../kit/state";
import { Authenticator, ChoosePassword, KeepCodes } from "./parts";
import { Scene, Steps } from "./scene";

const STEPS = ["Password", "Authenticator", "Backup codes"];

/** Opened from the link of /console setup. The token is behind the #, so it never reaches a server log. */
export function Setup() {
  const token = decodeURIComponent(useLocation().hash.slice(1));
  const [start, setStart] = useState<SetupStart | null>(null);
  const [problem, setProblem] = useState<unknown>(null);
  const [step, setStep] = useState(0);
  const [password, setPassword] = useState("");
  const [bootstrap, setBootstrap] = useState("");
  const [done, setDone] = useState<SetupDone | null>(null);

  useEffect(() => {
    if (!token) {
      return;
    }
    let left = false;
    send<SetupStart>("/setup/start", { token }).then(
      (answer) => !left && setStart(answer),
      (error: unknown) => !left && setProblem(error),
    );
    return () => {
      left = true;
    };
  }, [token]);

  if (!token || problem) {
    return (
      <Scene title="This link does not work" about="Setup links are used once and only work for a short time.">
        {problem ? <Failure error={problem} /> : null}
        <p>Run <code>/console setup</code> in game to get a new one.</p>
      </Scene>
    );
  }
  if (!start) {
    return <Scene title="Set up your access"><Waiting lines={4} /></Scene>;
  }
  return (
    <Scene
      title={done ? "Keep these codes" : "Set up your access"}
      about={done ? null : <>For {start.name}, role {start.role}. <Left until={start.expiresAt} over="The link has run out" /></>}
    >
      <Steps names={STEPS} at={step} />
      <Swap id={step} className="stack gap-5">
        {step === 0 ? (
          <ChoosePassword name={start.name} password={password} setPassword={setPassword} next={() => setStep(1)}
            check={(wanted) => send("/setup/password", { token, password: wanted })} />
        ) : step === 1 ? (
          <Authenticator secret={start.secret} uri={start.otpauthUri} back={() => setStep(0)} finish={async (code) => {
            const answer = await send<SetupDone>("/setup/complete", { token, password, code, bootstrapCode: bootstrap.trim() || null });
            setPassword("");
            setDone(answer);
            setStep(2);
            // The link is used up; it does not need to stay in the address bar.
            window.history.replaceState(window.history.state, "", "/setup");
          }}>
            {start.bootstrapCodeAccepted ? (
              <Field label="Bootstrap code" aside="optional"
                hint="For the first Manager. It is in the Core's log and lets you in at once; without it, another Manager has to approve you.">
                <TextInput value={bootstrap} onChange={setBootstrap} autoComplete="off" spellCheck={false} className="mono" />
              </Field>
            ) : null}
          </Authenticator>
        ) : done ? (
          <KeepCodes codes={done.backupCodes} name={start.name} action="Go to sign in" next={() => window.location.assign("/")}>
            {done.status === "ACTIVE" ? <Note tone="good">Your access is ready.</Note>
              : <Note tone="high">A Manager has to approve your access before you can sign in. They have been told.</Note>}
          </KeepCodes>
        ) : null}
      </Swap>
    </Scene>
  );
}
