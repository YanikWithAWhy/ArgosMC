import { remove, send } from "../../core/http";
import { useAction } from "../../core/query";
import { useAsk } from "../../kit/ask";

const REFRESH = ["/cases", "/players", "/punishments", "/waves", "/dashboard", "/inbox"];

/** What can be done with a verdict that waits for the ban wave, the same in its case and in the list of all of them. */
export function useWaiting(caseId: number, name: string) {
  const ask = useAsk();
  const path = `/cases/${caseId}/wave`;
  const now = useAction(async () => {
    await ask({ title: `Punish ${name} now?`, body: "The verdict does not wait for the ban wave.", action: "Punish now", danger: true });
    return send(`${path}/now`);
  }, { done: `${name} is punished`, refresh: REFRESH });
  const withdraw = useAction(() => remove(path), { done: "Verdict taken back", refresh: REFRESH });
  const drop = useAction(async () => {
    await ask({ title: `Drop the verdict on ${name}?`, body: "The case can be decided again. Nobody is punished.", action: "Drop verdict", danger: true });
    return send(`${path}/drop`);
  }, { done: "Verdict dropped", refresh: REFRESH });
  return { now, withdraw, drop };
}
