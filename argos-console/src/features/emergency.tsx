import { Siren } from "lucide-react";
import type { EmergencyState } from "../core/contract";
import { remove, send } from "../core/http";
import { useProof } from "../core/proof";
import { useAction, useCore } from "../core/query";
import { useSession } from "../core/session";
import { Left, When } from "../core/time";
import { useAsk } from "../kit/ask";
import { Button } from "../kit/button";
import { Fact, Facts, Page, Panel } from "../kit/data";
import { Linked, Who } from "../kit/marks";
import { Swap } from "../kit/motion";
import { Loaded, Note } from "../kit/state";

export function EmergencyPage() {
  const query = useCore<EmergencyState>("/emergency", { every: 10 });
  const { may } = useSession();
  const { recent } = useProof();
  const ask = useAsk();
  const refresh = ["/emergency", "/dashboard", "/status"];
  const on = useAction(async () => {
    const justification = await ask({
      title: "Switch emergency mode on?", danger: true, action: "Switch on",
      body: "Staff with the right for it can punish in game until it ends. Everyone sees the notice in the Console.",
      reason: { label: "What is going on?", required: true, max: 500 },
    });
    return recent("Switch emergency mode on", () => send("/emergency", { justification }));
  }, { done: "Emergency mode is on", refresh });
  const off = useAction(() => recent("Switch emergency mode off", () => remove("/emergency")), { done: "Emergency mode is off", refresh });
  return (
    <Page narrow title="Emergency mode" tab="Emergency mode" about="For the moment when the Console is too slow or cannot be reached: staff may punish in game.">
      <Loaded query={query} lines={5}>
        {({ emergency, inGamePunishmentsByConfig }) => (
          <Swap id={emergency ? "on" : "off"}>
            <Panel className={emergency ? "alarm" : ""}>
              <div className="stack gap-5">
                <div className="row gap-4">
                  <span className="alarm-sign" data-on={emergency !== null || undefined} aria-hidden><Siren size={26} /></span>
                  <div>
                    <p className="verdict-name">{emergency ? "Emergency mode is on" : "Emergency mode is off"}</p>
                    <p className="muted">{emergency ? <Left until={emergency.until} /> : "Punishments go through cases, as usual."}</p>
                  </div>
                </div>
                {emergency ? (
                  <Facts>
                    <Fact label="Switched on by"><Who person={emergency.enabledBy} />, <When at={emergency.since} /></Fact>
                    <Fact label="Ends by itself"><When at={emergency.until} /></Fact>
                    <Fact label="Why"><Linked text={emergency.justification} /></Fact>
                  </Facts>
                ) : null}
                {inGamePunishmentsByConfig ? <Note tone="high">The proxy's config allows punishments in game at all times, with or without emergency mode.</Note> : null}
                {may("emergency.switch") ? (
                  <div>{emergency
                    ? <Button tone="primary" busy={off.isPending} onClick={() => off.mutate()}>Switch off</Button>
                    : <Button tone="danger" busy={on.isPending} onClick={() => on.mutate()}>Switch on</Button>}</div>
                ) : null}
              </div>
            </Panel>
          </Swap>
        )}
      </Loaded>
    </Page>
  );
}
