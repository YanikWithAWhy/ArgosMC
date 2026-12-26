import { useState } from "react";
import type { Me, NewManager } from "../../core/contract";
import { send } from "../../core/http";
import { portalClosed } from "../../core/query";
import { Button } from "../../kit/button";
import { Swap } from "../../kit/motion";
import { Authenticator, ChoosePassword, KeepCodes } from "../access/parts";
import { StepHead } from "./guide";

/** What the Core gives back once: the first Manager, signed in, and their backup codes. */
export interface Made { backupCodes: string[]; me: Me }

/** Runs a request of this visit; if the visit is over, the page goes back to the code. */
async function visiting<T>(run: Promise<T>): Promise<T> {
  try {
    return await run;
  } catch (error) {
    portalClosed(error);
    throw error;
  }
}

export function MakeAccount({ player, back, done }: { player: NewManager; back: () => void; done: (made: Made) => void }) {
  const [password, setPassword] = useState("");
  const [chosen, setChosen] = useState(false);
  return (
    <Swap id={chosen ? "app" : "password"} className="stack gap-5 guide-narrow">
      {chosen ? (
        <>
          <StepHead title="Connect your phone">Every sign-in needs a code from an app besides the password, such as Aegis, 2FAS or Google Authenticator.</StepHead>
          <Authenticator secret={player.secret} uri={player.otpauthUri} back={() => setChosen(false)}
            finish={async (code) => done(await visiting(send<Made>("/onboarding/complete", { password, code })))} />
        </>
      ) : (
        <>
          <StepHead title="Choose a password">You sign in to the Console as {player.name} with it.</StepHead>
          <ChoosePassword name={player.name} password={password} setPassword={setPassword} next={() => setChosen(true)}
            check={(wanted) => visiting(send("/onboarding/password", { password: wanted }))}>
            <Button tone="quiet" onClick={back}>Back</Button>
          </ChoosePassword>
        </>
      )}
    </Swap>
  );
}

export function BackupStep({ made, next }: { made: Made; next: () => void }) {
  return (
    <div className="stack gap-5 guide-narrow">
      <StepHead title="Keep these codes">You are {made.me.role} now and signed in.</StepHead>
      <KeepCodes codes={made.backupCodes} name={made.me.name} action="Continue" next={next} />
    </div>
  );
}
