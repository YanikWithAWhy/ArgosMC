import { ListChecks } from "lucide-react";
import type { Me, OnboardingStep } from "../../core/contract";
import { change, read } from "../../core/http";
import { keyOf, queries, useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { Button, ButtonLink } from "../../kit/button";
import { Reveal } from "../../kit/motion";
import { Note } from "../../kit/state";

interface Progress { next: OnboardingStep }

const LEFT: Record<OnboardingStep, string> = {
  TEAM: "Your team and the rules are still open.",
  RULES: "The rules are still open.",
  DONE: "",
};

/** On the overview, for a Manager who left the setup before its end. */
export function SetupLeft() {
  const { me } = useSession();
  const { data } = useCore<Progress>("/onboarding/progress", { enabled: me.owner, fresh: 60 });
  const drop = useAction(() => change<Progress>("/onboarding/progress", { next: "DONE" }), {
    then: (answer) => queries.setQueryData(keyOf("/onboarding/progress"), answer),
  });
  const next = data?.next ?? "DONE";
  return (
    <Reveal show={next !== "DONE"}>
      <Note icon={ListChecks} action={(
        <span className="line">
          <ButtonLink small to="/onboarding">Continue setup</ButtonLink>
          <Button small tone="quiet" busy={drop.isPending} onClick={() => drop.mutate()}>Mark as done</Button>
        </span>
      )}>
        <p><span className="strong">Argos is not fully set up.</span> {LEFT[next]}</p>
      </Note>
    </Reveal>
  );
}

/** Whether someone who just signed in should go on with the setup. */
export async function setupWaits(me: Me): Promise<boolean> {
  if (!me.owner) {
    return false;
  }
  try {
    return (await read<Progress>("/onboarding/progress")).next !== "DONE";
  } catch {
    return false;
  }
}
