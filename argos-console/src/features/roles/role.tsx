import { Trash2 } from "lucide-react";
import { useMemo, useState } from "react";
import { useNavigate, useParams } from "react-router";
import type { Permission, RankRule, Role, RoleRules, Roles } from "../../core/contract";
import { change, explain, remove, send } from "../../core/http";
import { useLeaving } from "../../core/leaving";
import { useProof } from "../../core/proof";
import { useAction, useCore } from "../../core/query";
import { PERMISSION, RANK_RULE, plural } from "../../core/words";
import { useAsk } from "../../kit/ask";
import { Button, ButtonLink, Copy } from "../../kit/button";
import { Page, Panel } from "../../kit/data";
import { Choice, Field, NumberInput, SaveBar, TextInput, Tick, Toggle } from "../../kit/field";
import { Reveal } from "../../kit/motion";
import { Empty, Loaded, Note } from "../../kit/state";

const FRESH: RoleRules = {
  correctionMinutes: 5, correctOthers: "HIGHER", revoke: "HIGHER", revokeOwnAnytime: false, handTo: "SAME_OR_HIGHER",
  takeOverFrom: "ANY", punishStaff: "HIGHER", approvedBy: "SAME_OR_HIGHER", decideUnassigned: false, answerOwnAppeals: true,
};

export function RolePage() {
  const { id = "" } = useParams();
  const query = useCore<Roles>("/roles");
  if (!query.data) {
    return <Page title="Role" tab="Role"><Loaded query={query} lines={9}>{() => null}</Loaded></Page>;
  }
  const role = query.data.roles.find((one) => String(one.id) === id) ?? null;
  if (!role && id !== "new") {
    return <Page title="Role" tab="Role"><Empty title="There is no such role" action={<ButtonLink to="/manage/roles">All roles</ButtonLink>} /></Page>;
  }
  if (role?.owner) {
    return (
      <Page narrow title={role.name} tab={role.name} about={`${plural(role.members, "person", "people")} with this role.`} actions={<ButtonLink to="/manage/roles">All roles</ButtonLink>}>
        <Note>This role always has every permission, stands above all others and cannot be changed. So there is always someone who can repair the rest.</Note>
      </Page>
    );
  }
  return <Editor key={id} role={role} data={query.data} />;
}

/** Rank rules read as sentences: "Changes verdicts of [lower roles]". The words differ with what the rule is about. */
const BELOW: Record<RankRule, string> = { HIGHER: "Only lower roles", SAME_OR_HIGHER: "Lower roles and their own", ANY: "Any role", NONE: "Nobody" };
interface RankField { key: keyof RoleRules; label: string; options: RankRule[]; words: Record<RankRule, string>; needs?: Permission }
const RANKS: RankField[] = [
  { key: "takeOverFrom", label: "Takes cases over from", options: ["HIGHER", "SAME_OR_HIGHER", "ANY", "NONE"], words: BELOW, needs: "cases.take_over" },
  { key: "handTo", label: "Hands cases to", options: ["SAME_OR_HIGHER", "ANY"], words: BELOW, needs: "cases.assign" },
  { key: "correctOthers", label: "Changes verdicts of", options: ["HIGHER", "SAME_OR_HIGHER", "ANY", "NONE"], words: BELOW, needs: "cases.correct_others" },
  { key: "revoke", label: "Revokes punishments by", options: ["HIGHER", "SAME_OR_HIGHER"], words: BELOW, needs: "punish.revoke" },
  { key: "punishStaff", label: "Punishes staff with", options: ["HIGHER", "SAME_OR_HIGHER", "NONE"], words: { ...BELOW, NONE: "No role, never staff" } },
];

/** The Core makes the node of a role from its name when none is given, and holds names to be the same like this. */
const nodeOf = (name: string) => name.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "");
const plainly = (name: string) => name.trim().replace(/\s+/g, " ").toLowerCase();

function Editor({ role, data }: { role: Role | null; data: Roles }) {
  const { always } = useProof();
  const ask = useAsk();
  const navigate = useNavigate();
  const [name, setName] = useState(role?.name ?? "");
  const [node, setNode] = useState(role?.node ?? "");
  const [chosen, setChosen] = useState<ReadonlySet<Permission>>(new Set(role?.permissions ?? ["cases.view"]));
  const [secondApproval, setSecondApproval] = useState(role?.secondApproval ?? true);
  const [rules, setRules] = useState<RoleRules>(role?.rules ?? FRESH);
  const [tried, setTried] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const state = JSON.stringify([name.trim(), node.trim(), [...chosen].sort(), secondApproval, rules]);
  const [saved] = useState(state);
  const changed = state !== saved;
  const leaving = useLeaving(changed);
  const others = data.roles.filter(({ id }) => id !== role?.id);
  const twin = others.find((one) => plainly(one.name) === plainly(name));
  const used = node || nodeOf(name);
  const holder = others.find((one) => one.node === used);
  const wrongName = twin ? `There already is a role called ${twin.name}` : tried && !name.trim() ? "Give the role a name" : null;
  const wrongNode = !/^[a-z0-9_-]{0,32}$/.test(node) ? "Up to 32 of a to z, 0 to 9, - and _"
    : name.trim() && !used ? "Write one, the name has nothing from a to z or 0 to 9 in it"
    : used === data.probe ? "Argos needs this one itself"
    : holder && (node || !twin) ? `${holder.name} already has this one` : null;
  const minutesOk = Number.isInteger(rules.correctionMinutes) && rules.correctionMinutes >= 0 && rules.correctionMinutes <= 60;
  const complete = name.trim() !== "" && !twin && !wrongNode && minutesOk;
  const groups = useMemo(() => {
    const found = new Map<string, Roles["permissions"]>();
    for (const one of data.permissions) {
      found.set(one.group, [...(found.get(one.group) ?? []), one]);
    }
    return [...found];
  }, [data.permissions]);
  const leave = () => { leaving.allow(); void navigate("/manage/roles"); };
  const save = useAction(() => {
    const body = { name: name.trim(), permissions: [...chosen], node, secondApproval, rules };
    return always(role ? `Change the role ${role.name}` : `Add the role ${name.trim()}`, (proof) => role ? change(`/roles/${role.id}`, body, proof) : send("/roles", body, proof));
  }, { done: role ? "Role saved" : "Role added", refresh: ["/roles", "/staff"], then: leave, failed: (error) => { setProblem(explain(error)); return true; } });
  const drop = useAction(async () => {
    await ask({ title: `Delete ${role!.name}?`, body: "This cannot be undone.", action: "Delete role", danger: true });
    return always(`Delete the role ${role!.name}`, (proof) => remove(`/roles/${role!.id}`, proof));
  }, { done: "Role deleted", refresh: ["/roles"], then: leave });
  const rule = <K extends keyof RoleRules>(key: K, value: RoleRules[K]) => setRules({ ...rules, [key]: value });
  const has = (permission: Permission | undefined) => !permission || chosen.has(permission);
  const mark = (keys: Permission[], on: boolean) => {
    const next = new Set(chosen);
    keys.forEach((key) => on ? next.add(key) : next.delete(key));
    setChosen(next);
  };
  return (
    <Page title={role?.name ?? "New role"} tab={role?.name ?? "New role"}
      about={role ? (role.members ? `${plural(role.members, "person has", "people have")} this role. Changes count for them at once.` : "Nobody has this role.") : "It starts below all other roles. You can move it up afterwards."}
      actions={role ? <Button icon={Trash2} disabled={role.members > 0} title={role.members > 0 ? "Give its members another role first" : undefined} busy={drop.isPending} onClick={() => drop.mutate()}>Delete role</Button> : null}>
      <form className="stack gap-4" noValidate onSubmit={(event) => {
        event.preventDefault();
        setTried(true);
        setProblem(null);
        if (complete) {
          save.mutate();
        }
      }}>
        <Panel>
          <div className="pair">
            <Field label="Name" error={wrongName}><TextInput value={name} onChange={setName} maxLength={32} autoFocus={!role} /></Field>
            <Field label="Permission node" aside="optional" hint={<>For roles from permission nodes: <code>{data.nodePrefix}{used || "name"}</code>{used ? <Copy text={data.nodePrefix + used} label="Copy node" /> : null}</>} error={wrongNode}>
              <TextInput value={node} onChange={(next) => setNode(next.toLowerCase())} maxLength={32} spellCheck={false} autoCapitalize="off" className="mono" />
            </Field>
          </div>
        </Panel>
        <Panel title="Permissions" actions={<span className="muted">{chosen.size} chosen</span>}>
          <div className="rights">
            {groups.map(([group, permissions]) => {
              const free = permissions.filter(({ assignable }) => assignable).map(({ key }) => key);
              const on = free.filter((key) => chosen.has(key)).length;
              return (
                <fieldset key={group} className="plain right-group">
                  <legend className="row"><span className="field-label">{group}</span>
                    <button type="button" className="btn btn-quiet btn-small" onClick={() => mark(free, on < free.length)}>{on < free.length ? "All" : "None"}</button></legend>
                  {permissions.map(({ key, description, assignable }) => (
                    <Tick key={key} checked={chosen.has(key)} disabled={!assignable} onChange={(next) => mark([key], next)}
                      label={PERMISSION[key]} hint={`${description}${assignable ? "" : ". Only the highest role has this"}`} />
                  ))}
                </fieldset>
              );
            })}
          </div>
        </Panel>
        <Panel title="Rules between roles">
          <div className="stack gap-5">
            <div className="rule-grid">
              {RANKS.filter(({ needs }) => has(needs)).map(({ key, label, options, words }) => (
                <Field key={key} label={label}><Choice<RankRule> value={rules[key] as RankRule} onChange={(next) => rule(key, next)} options={options.map((one) => ({ value: one, label: words[one] }))} /></Field>
              ))}
              <Field label="Own verdicts can be changed for" hint="0 to 60 minutes" error={minutesOk ? null : "Choose 0 to 60 minutes"}>
                <NumberInput label="Minutes to change own verdicts" value={rules.correctionMinutes} min={0} max={60} unit="minutes" onChange={(next) => rule("correctionMinutes", next ?? Number.NaN)} />
              </Field>
            </div>
            <Toggle checked={rules.decideUnassigned} onChange={(next) => rule("decideUnassigned", next)} label="Decides cases nobody has" hint="Without taking them first; deciding takes the case along the way." />
            <Toggle checked={rules.revokeOwnAnytime} onChange={(next) => rule("revokeOwnAnytime", next)} label="Revokes own punishments at any time" hint="Otherwise only as long as the verdict can be changed." />
            <Toggle checked={rules.answerOwnAppeals} onChange={(next) => rule("answerOwnAppeals", next)} label="Answers appeals against own punishments" hint="Switch it off to have someone else look at them." />
            <Toggle checked={secondApproval} onChange={setSecondApproval} label="Permanent bans need a second person" hint="The case waits until someone else approves the verdict." />
            <Reveal show={secondApproval}>
              <Field label="Who approves"><Choice<RankRule> value={rules.approvedBy} onChange={(next) => rule("approvedBy", next)} options={(["HIGHER", "SAME_OR_HIGHER"] as const).map((one) => ({ value: one, label: RANK_RULE[one] }))} /></Field>
            </Reveal>
          </div>
        </Panel>
        <SaveBar changed={changed || !role} problem={problem ?? (tried && !complete ? "Something is missing or taken. It is marked in red." : null)}>
          <ButtonLink to="/manage/roles">Cancel</ButtonLink>
          <Button type="submit" tone="primary" busy={save.isPending} disabled={!changed && role !== null}>{role ? "Save role" : "Add role"}</Button>
        </SaveBar>
      </form>
    </Page>
  );
}
