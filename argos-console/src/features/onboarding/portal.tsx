import { useState } from "react";
import { Navigate, useSearchParams } from "react-router";
import type { Me, OnboardingStep, Portal, PortalServers, Reason, Roles, Server, StaffRow } from "../../core/contract";
import { change } from "../../core/http";
import { ProofHost } from "../../core/proof";
import { ME, keyOf, queries, useAction, useCore } from "../../core/query";
import { SessionProvider, useMe } from "../../core/session";
import { plural } from "../../core/words";
import { AskHost } from "../../kit/ask";
import { ButtonLink } from "../../kit/button";
import { Failure, Waiting } from "../../kit/state";
import { Scene } from "../access/scene";
import { BackupStep, MakeAccount, type Made } from "./account";
import { ConnectServers, type Tokens } from "./connect";
import { Door } from "./door";
import { Guide, type StepKey } from "./guide";
import { ChoosePlayer } from "./player";
import { Ready } from "./ready";
import { CheckRules } from "./rules";
import { SetUpTeam } from "./team";

/**
 * Sets up Argos in the browser. Until the first Manager has an account, the bootstrap code opens it; from then on it
 * goes on with their login. The step is in the address, so the browser's back button works.
 */
export function Onboarding() {
  const me = useMe();
  // The backup codes are only here, so they stay in view although the new Manager is signed in already.
  const [made, setMade] = useState<Made | null>(null);
  if (me.isPending) {
    return <div className="alone"><Waiting lines={3} label="Loading the setup" /></div>;
  }
  if (me.data === undefined) {
    return <div className="alone"><Failure error={me.error} retry={() => void me.refetch()} /></div>;
  }
  if (me.data && !made) {
    return (
      <SessionProvider me={me.data}>
        <ProofHost><AskHost><AfterAccount me={me.data} /></AskHost></ProofHost>
      </SessionProvider>
    );
  }
  return (
    <BeforeAccount made={made} leave={() => setMade(null)} done={(answer) => {
      setMade(answer);
      queries.setQueryData(ME, answer.me);
    }} />
  );
}

const connectedOf = (servers: Server[]) => {
  const used = servers.filter(({ revokedAt }) => revokedAt === null);
  return used.length ? `${used.filter(({ connected }) => connected).length} of ${used.length} connected` : "None yet";
};

function useStep(): [string | null, (step: StepKey) => void] {
  const [params, setParams] = useSearchParams();
  return [params.get("step"), (step) => setParams({ step })];
}

function BeforeAccount({ made, done, leave }: { made: Made | null; done: (made: Made) => void; leave: () => void }) {
  const portal = useCore<Portal>("/onboarding", { every: 60 });
  const visit = portal.data?.open ? portal.data.visit : null;
  const servers = useCore<PortalServers>("/onboarding/servers", { every: 3, enabled: Boolean(visit) && !made });
  const [wanted, go] = useStep();
  const [tokens, setTokens] = useState<Tokens>({});

  if (made) {
    return (
      <Guide step="access" facts={{ servers: servers.data && connectedOf(servers.data.servers), player: made.me.name }} go={{}}>
        <BackupStep made={made} next={leave} />
      </Guide>
    );
  }
  if (portal.data === undefined) {
    return <div className="alone">{portal.isError ? <Failure error={portal.error} retry={() => void portal.refetch()} /> : <Waiting lines={3} label="Loading the setup" />}</div>;
  }
  if (!portal.data.open) {
    return (
      <Scene title="Argos is set up" about="A Manager has access already, so the bootstrap code opens nothing any more. They give you a role, and then you type /console setup in game.">
        <div><ButtonLink tone="primary" to="/">Go to sign in</ButtonLink></div>
      </Scene>
    );
  }
  if (!visit) {
    return <Door portal={portal.data} />;
  }
  const { player } = visit;
  const step: StepKey = wanted === "access" && player ? "access" : wanted === "player" || wanted === "access" ? "player" : "servers";
  return (
    <Guide step={step} facts={{ servers: servers.data && connectedOf(servers.data.servers), player: player?.name }}
      go={{ servers: () => go("servers"), player: () => go("player"), ...(player ? { access: () => go("access") } : {}) }}>
      {step === "servers" ? <ConnectServers tokens={tokens} keep={({ name, token }) => setTokens((now) => ({ ...now, [name]: token }))} next={() => go("player")} />
        : step === "access" && player ? <MakeAccount key={player.id} player={player} back={() => go("player")} done={done} />
          : <ChoosePlayer chosen={player} back={() => go("servers")} next={() => go("access")} />}
    </Guide>
  );
}

function AfterAccount({ me }: { me: Me }) {
  const progress = useCore<{ next: OnboardingStep }>("/onboarding/progress", { enabled: me.owner, fresh: 60 });
  const servers = useCore<Server[]>("/servers", { enabled: me.owner, every: 10 });
  const roles = useCore<Roles>("/roles", { enabled: me.owner });
  const staff = useCore<StaffRow[]>("/staff", { enabled: me.owner });
  const rules = useCore<Reason[]>("/catalog", { enabled: me.owner });
  const [wanted, go] = useStep();
  const [ready, setReady] = useState(false);
  const move = useAction((next: OnboardingStep) => change<{ next: OnboardingStep }>("/onboarding/progress", { next }), {
    then: (answer) => {
      queries.setQueryData(keyOf("/onboarding/progress"), answer);
      if (answer.next === "DONE") {
        setReady(true);
      } else {
        go(answer.next === "TEAM" ? "team" : "rules");
      }
    },
  });
  if (!me.owner || (progress.data?.next === "DONE" && !ready)) {
    return <Navigate to="/" replace />;
  }
  if (progress.data === undefined) {
    return <div className="alone">{progress.isError ? <Failure error={progress.error} retry={() => void progress.refetch()} /> : <Waiting lines={3} label="Loading the setup" />}</div>;
  }
  const step = ready ? "ready" : wanted === "team" || wanted === "rules" ? wanted : progress.data.next === "RULES" ? "rules" : "team";
  const others = staff.data?.filter(({ id, role }) => role && id !== me.id).length ?? 0;
  const facts = {
    servers: servers.data && connectedOf(servers.data),
    player: me.name,
    access: "Password and app",
    team: roles.data?.source === "NODES" ? "Roles from nodes" : others ? plural(others, "person", "people") : null,
    rules: rules.data ? `${rules.data.filter(({ active }) => active).length} in use` : null,
  };
  return (
    <Guide step={step} facts={facts} go={ready ? {} : { team: () => go("team"), rules: () => go("rules") }}
      foot={ready ? null : <ButtonLink tone="quiet" to="/">Finish later</ButtonLink>}>
      {step === "ready" ? <Ready name={me.name} /> : step === "rules"
        ? <CheckRules back={() => go("team")} next={() => move.mutate("DONE")} busy={move.isPending} />
        : <SetUpTeam next={() => move.mutate("RULES")} />}
    </Guide>
  );
}
