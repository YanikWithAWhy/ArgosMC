import { useId, useState, type ReactNode } from "react";
import type { Person, PlayerRow, Role, Roles, RoleSource, StaffRow } from "../../core/contract";
import { search, send } from "../../core/http";
import { useProof } from "../../core/proof";
import { useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { Ago } from "../../core/time";
import { plural } from "../../core/words";
import { Button, CopyButton } from "../../kit/button";
import { Panel } from "../../kit/data";
import { Choice, SearchInput } from "../../kit/field";
import { Online } from "../../kit/marks";
import { Swap } from "../../kit/motion";
import { Loaded, Note } from "../../kit/state";
import { StarNote } from "../roles/star";
import { StepHead } from "./guide";

const NONE = "none";
/** How many players show before someone searches. */
const FEW = 8;

/** Whom the new Manager gives which role, by player. */
type Given = ReadonlyMap<string, { person: Person; role: string }>;

export function SetUpTeam({ next }: { next: () => void }) {
  const roles = useCore<Roles>("/roles");
  const staff = useCore<StaffRow[]>("/staff");
  return (
    <div className="stack gap-5">
      <StepHead title="Who works here?">
        Every staff member has a role, and the role decides what they may do in game and in the Console. Decide where roles come from.
      </StepHead>
      <Loaded query={roles} lines={6}>
        {(data) => <Loaded query={staff} lines={6}>{(rows) => <Team roles={data} staff={rows} next={next} />}</Loaded>}
      </Loaded>
    </div>
  );
}

function Team({ roles, staff, next }: { roles: Roles; staff: StaffRow[]; next: () => void }) {
  const { always } = useProof();
  const [source, setSource] = useState<RoleSource>(roles.source);
  const [given, setGiven] = useState<Given>(new Map());
  const people = source === "CONSOLE" ? [...given.values()] : [];
  const changed = source !== roles.source || people.length > 0;
  const save = useAction(() => always(people.length ? `Give ${plural(people.length, "person", "people")} a role` : "Change where roles come from", (proof) =>
    send("/onboarding/team", { source, people: people.map(({ person, role }) => ({ id: person.id, roleId: Number(role) })) }, proof)), {
    done: "The team is set up", refresh: ["/roles", "/staff", "/dashboard"], then: next,
  });
  const losing = source === "NODES" && roles.source === "CONSOLE" ? staff.filter(({ role }) => role && !role.owner).length : 0;
  return (
    <div className="stack gap-5">
      <div className="choice-cards" role="radiogroup" aria-label="Where roles come from">
        <Origin value="NODES" chosen={source} choose={setSource} title="Your permissions plugin">
          Staff get a role with a permission node, for example in LuckPerms. Good when your ranks are kept there already.
        </Origin>
        <Origin value="CONSOLE" chosen={source} choose={setSource} title="The Console">
          You give everyone their role here. Good when few people work here, or you have no permissions plugin.
        </Origin>
      </div>
      {losing ? <Note tone="high">{plural(losing, "person", "people")} with a role from the Console will lose it, unless they have its node in game.</Note> : null}
      <Swap id={source} className="stack gap-3">
        {source === "NODES" ? <Nodes roles={roles} /> : <People roles={roles.roles} staff={staff} given={given} give={setGiven} />}
      </Swap>
      <p className="soft">Staff make their own Console account: they type <code>/console setup</code> in game and open the link. You approve them on the Team page.</p>
      <div className="line guide-actions">
        <Button tone="primary" busy={save.isPending} onClick={() => (changed ? save.mutate() : next())}>{changed ? "Save and continue" : "Continue"}</Button>
        {changed ? <Button tone="quiet" onClick={next}>Skip without saving</Button> : null}
      </div>
    </div>
  );
}

function Origin({ value, chosen, choose, title, children }: {
  value: RoleSource;
  chosen: RoleSource;
  choose: (source: RoleSource) => void;
  title: string;
  children: ReactNode;
}) {
  const id = useId();
  return (
    <label className="choice-card" data-on={value === chosen || undefined}>
      <input type="radio" name="source" className="candidate-dot" checked={value === chosen} onChange={() => choose(value)} aria-labelledby={id} aria-describedby={`${id}-about`} />
      <span className="stack gap-1">
        <span id={id} className="strong">{title}</span>
        <span id={`${id}-about`} className="soft">{children}</span>
      </span>
    </label>
  );
}

function Nodes({ roles }: { roles: Roles }) {
  return (
    <>
      <Panel flush>
        <ul className="entries">
          {roles.roles.filter(({ node }) => node).map((role) => (
            <li key={role.id} className="entry node-entry">
              <span className="strong">{role.name}</span>
              <code className="grow break">{roles.nodePrefix}{role.node}</code>
              <CopyButton small text={`${roles.nodePrefix}${role.node}`} label={`Copy the node of ${role.name}`} />
            </li>
          ))}
        </ul>
      </Panel>
      <StarNote roles={roles.roles} />
    </>
  );
}

function People({ roles, staff, given, give }: { roles: Role[]; staff: StaffRow[]; given: Given; give: (given: Given) => void }) {
  const { me } = useSession();
  const [text, setText] = useState("");
  const query = useCore<PlayerRow[]>(`/players${search({ q: text.trim() })}`, { every: 10, keep: true });
  const known = new Map(staff.map((row) => [row.id, row.role]));
  const set = (person: Person, role: string) => {
    const next = new Map(given);
    if (role === NONE || Number(role) === known.get(person.id)?.id) {
      next.delete(person.id);
    } else {
      next.set(person.id, { person, role });
    }
    give(next);
  };
  const options = roles.map(({ id, name, owner }) => ({ value: String(id), label: name, ...(owner ? { hint: "May do everything" } : {}) }));
  return (
    <>
      <SearchInput label="Find a player" value={text} onChange={setText} />
      <Loaded query={query} lines={4}>
        {(players) => {
          const others = players.filter(({ id }) => id !== me.id).slice(0, FEW);
          const listed = new Set(others.map(({ id }) => id));
          // Whoever got a role stays in view, whatever is searched for next.
          const rows: (Person & Partial<PlayerRow>)[] = [...[...given.values()].map(({ person }) => person).filter(({ id }) => !listed.has(id)), ...others];
          return rows.length ? (
            <Panel flush>
              <ul className="entries">
                {rows.map((player) => {
                  const has = known.get(player.id);
                  return (
                    <li key={player.id} className="entry person-entry">
                      <span className="grow">
                        <span className="strong" translate="no">{player.name}</span>
                        <span className="small muted pick-detail">{player.online ? <Online online label /> : player.lastSeen ? <>Seen <Ago at={player.lastSeen} /></> : null}</span>
                      </span>
                      <Choice label={`Role of ${player.name}`} value={given.get(player.id)?.role ?? (has ? String(has.id) : NONE)} onChange={(role) => set(player, role)}
                        options={has ? options : [{ value: NONE, label: "No role" }, ...options]} />
                    </li>
                  );
                })}
              </ul>
            </Panel>
          ) : <p className="muted">{text ? `Nobody whose name starts with “${text}” has joined yet.` : "Nobody else has joined yet. You can add people later on the Team page."}</p>;
        }}
      </Loaded>
    </>
  );
}
