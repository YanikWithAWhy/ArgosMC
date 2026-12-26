import { ArrowDown, ArrowUp, Copy, EllipsisVertical, Plus, Trash2 } from "lucide-react";
import { createContext, use, useState, type ReactNode } from "react";
import { useNavigate, useParams } from "react-router";
import type { ActionType, ConditionType, Panoptes, Reason, Rule, RuleAction, Trigger } from "../../core/contract";
import { change, explain, remove, send } from "../../core/http";
import { useLeaving } from "../../core/leaving";
import { useAction, useCore } from "../../core/query";
import { useAsk } from "../../kit/ask";
import { Button, ButtonLink } from "../../kit/button";
import { Page, Panel } from "../../kit/data";
import { Chips, Choice, Field, NumberInput, SaveBar, TextArea, TextInput, Tick, Toggle } from "../../kit/field";
import { AnimatePresence, leave, m, settle } from "../../kit/motion";
import { Menu, MenuItem, MenuLine } from "../../kit/overlay";
import { Empty, Loaded } from "../../kit/state";
import { Hits } from "./hits";
import {
  ACTIONS, CONDITIONS, DAYS, TRIGGERS, UNITS, aboutPunishments, actionsIn, blocksOf, copyStep, deedOf, hasText, kindOf, newAction, newCheck, newDo,
  newIf, stepsFrom, unitOf, wrongAction, wrongCheck, wrongSteps, type Amount, type Check, type Step,
} from "./model";
import { keep } from "./rules";

export function RulePage() {
  const { id = "" } = useParams();
  const query = useCore<Panoptes>("/panoptes", { fresh: 60 });
  if (!query.data) {
    return <Page title="Rule" tab="Rule"><Loaded query={query} lines={9}>{() => null}</Loaded></Page>;
  }
  const rule = query.data.rules.find((one) => String(one.id) === id) ?? null;
  if (!rule && id !== "new") {
    return <Page title="Rule" tab="Rule"><Empty title="There is no such rule" action={<ButtonLink to="/manage/panoptes">All rules</ButtonLink>} /></Page>;
  }
  return <Editor key={id} rule={rule} mayManage={query.data.mayManage} mayCommand={query.data.mayCommand} />;
}

/** What every part of the tree needs to know, however deep it sits. */
interface Surroundings {
  triggers: ReadonlySet<Trigger>;
  reasons: Reason[];
  mayCommand: boolean;
  /** After the first try to save, what is missing is marked. */
  tried: boolean;
  locked: boolean;
}
const RuleContext = createContext<Surroundings>({ triggers: new Set(), reasons: [], mayCommand: false, tried: false, locked: true });

function Editor({ rule, mayManage, mayCommand }: { rule: Rule | null; mayManage: boolean; mayCommand: boolean }) {
  const ask = useAsk();
  const navigate = useNavigate();
  const catalog = useCore<Reason[]>("/catalog", { fresh: 300 });
  const [name, setName] = useState(rule?.name ?? "");
  const [triggers, setTriggers] = useState<ReadonlySet<Trigger>>(new Set(rule?.triggers ?? ["chat"]));
  const [steps, setSteps] = useState<Step[]>(() => {
    if (rule) {
      return stepsFrom(rule.blocks);
    }
    // A new rule starts as a whole one, to be changed and not to be built from nothing.
    const first = newIf("words");
    return [first.kind === "if" ? { ...first, then: [newDo("block")] } : first];
  });
  const [enabled, setEnabled] = useState(rule?.enabled ?? true);
  const [testMode, setTestMode] = useState(rule?.testMode ?? true);
  const [tried, setTried] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const body = { name: name.trim(), triggers: [...triggers], blocks: blocksOf(steps), enabled, testMode };
  const state = JSON.stringify(body);
  const [saved] = useState(state);
  const changed = state !== saved;
  const leaving = useLeaving(changed);
  const done = (next: Panoptes) => { keep(next); leaving.allow(); void navigate("/manage/panoptes"); };
  const save = useAction(() => rule ? change<Panoptes>(`/panoptes/rules/${rule.id}`, body) : send<Panoptes>("/panoptes/rules", body), {
    done: rule ? "Rule saved, all servers use it now" : "Rule added", then: done, failed: (error) => { setProblem(explain(error)); return true; },
  });
  const drop = useAction(async () => {
    await ask({ title: `Delete ${rule!.name}?`, body: "It stops at once on every server. Its hits stay.", action: "Delete rule", danger: true });
    return remove<Panoptes>(`/panoptes/rules/${rule!.id}`);
  }, { done: "Rule deleted", then: done });
  const missing = !name.trim() ? "Give the rule a name." : !triggers.size ? "Choose what the rule waits for."
    : !actionsIn(steps) ? "Give the rule at least one thing to do." : wrongSteps(steps, triggers) ? "Something in the steps is missing. It is marked in red." : null;
  const detail = TRIGGERS.flatMap(({ items }) => items).filter(({ value, detail: said }) => said && triggers.has(value));
  return (
    <Page title={rule?.name ?? "New rule"} tab={rule?.name ?? "New rule"}
      actions={rule && mayManage ? <Button icon={Trash2} busy={drop.isPending} onClick={() => drop.mutate()}>Delete rule</Button> : null}>
      <RuleContext value={{ triggers, reasons: catalog.data ?? [], mayCommand, tried, locked: !mayManage }}>
        <form noValidate className="stack gap-4" onSubmit={(event) => {
          event.preventDefault();
          setTried(true);
          setProblem(null);
          if (!missing) {
            save.mutate();
          }
        }}>
          <fieldset className="plain columns" disabled={!mayManage}>
            <legend className="sr-only">Rule</legend>
            <div className="stack gap-4">
              <Panel title="When">
                <div className="stack gap-4">
                  {TRIGGERS.map(({ group, items }) => (
                    <div key={group} className="trigger-group"><span className="muted">{group}</span>
                      <Chips label={group} value={triggers} onChange={setTriggers} options={items} /></div>
                  ))}
                  {tried && !triggers.size ? <p className="field-error" role="alert">Choose at least one</p> : null}
                  {detail.length ? <p className="field-hint">As the detail, conditions see {detail.map(({ label, detail: said }) => `${said} (${label.toLowerCase()})`).join(", ")}.</p> : null}
                </div>
              </Panel>
              <Panel title="Then">
                <Steps steps={steps} onChange={setSteps} depth={1} />
              </Panel>
            </div>
            <div className="stack gap-4 beside">
              <Panel title="Rule">
                <div className="stack gap-5">
                  <Field label="Name" error={tried && !name.trim() ? "Give the rule a name" : null}><TextInput value={name} onChange={setName} maxLength={64} autoFocus={!rule} /></Field>
                  <Toggle checked={enabled} onChange={setEnabled} disabled={!mayManage} label="On" hint="All servers use changes within seconds." />
                  <Toggle checked={testMode} onChange={setTestMode} disabled={!mayManage} label="Test mode" hint="Only records what it would do. Look at the hits before you switch it off." />
                </div>
              </Panel>
            </div>
          </fieldset>
          {mayManage ? (
            <SaveBar changed={changed || !rule} problem={tried && missing ? missing : problem}>
              <ButtonLink to="/manage/panoptes">Cancel</ButtonLink>
              <Button type="submit" tone="primary" busy={save.isPending} disabled={rule !== null && !changed}>{rule ? "Save rule" : "Add rule"}</Button>
            </SaveBar>
          ) : null}
        </form>
      </RuleContext>
      {rule ? <Panel title="Last hits of this rule"><Hits only={rule.id} /></Panel> : null}
    </Page>
  );
}

// Steps -----------------------------------------------------------------------------------------------------------

const DEEPEST = 8;

function Steps({ steps, onChange, depth }: { steps: Step[]; onChange: (steps: Step[]) => void; depth: number }) {
  const { locked } = use(RuleContext);
  const put = (index: number, step: Step) => onChange(steps.map((one, at) => at === index ? step : one));
  const shift = (index: number, by: number) => {
    const next = [...steps];
    const [moved] = next.splice(index, 1);
    next.splice(index + by, 0, moved!);
    onChange(next);
  };
  return (
    <div className="stack gap-3">
      {steps.length ? (
        <ol className="flow">
          <AnimatePresence initial={false}>
            {steps.map((step, index) => {
              const menu = locked ? null : (
                <Menu trigger={<button type="button" className="icon-btn" aria-label="Move, copy or remove this step"><EllipsisVertical size={17} aria-hidden /></button>}>
                  <MenuItem icon={ArrowUp} disabled={index === 0} onSelect={() => shift(index, -1)}>Move up</MenuItem>
                  <MenuItem icon={ArrowDown} disabled={index === steps.length - 1} onSelect={() => shift(index, 1)}>Move down</MenuItem>
                  <MenuItem icon={Copy} onSelect={() => onChange([...steps.slice(0, index + 1), copyStep(step), ...steps.slice(index + 1)])}>Copy</MenuItem>
                  <MenuLine />
                  <MenuItem icon={Trash2} danger onSelect={() => onChange(steps.filter((one) => one !== step))}>Remove</MenuItem>
                </Menu>
              );
              return (
                <m.li key={step.key} layout="position" initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, transition: leave }} transition={settle}>
                  {step.kind === "do" ? <Deed action={step.action} onChange={(action) => put(index, { ...step, action })} menu={menu} /> : (
                    <div className="branch">
                      <div className="branch-if">
                        <span className="branch-word">If</span>
                        <CheckForm check={step.check} onChange={(check) => put(index, { ...step, check })} depth={1} />
                        {menu}
                      </div>
                      <Way word="then"><Steps steps={step.then} onChange={(then) => put(index, { ...step, then })} depth={depth + 1} /></Way>
                      <Way word="otherwise"><Steps steps={step.else} onChange={(other) => put(index, { ...step, else: other })} depth={depth + 1} /></Way>
                    </div>
                  )}
                </m.li>
              );
            })}
          </AnimatePresence>
        </ol>
      ) : null}
      {locked ? (steps.length ? null : <p className="muted">Nothing</p>) : (
        <div className="line gap-1">
          <AddDeed onAdd={(type) => onChange([...steps, newDo(type)])} />
          {depth < DEEPEST ? <AddCheck label="Condition" onAdd={(type) => onChange([...steps, newIf(type)])} /> : null}
        </div>
      )}
    </div>
  );
}

const Way = ({ word, children }: { word: string; children: ReactNode }) => <div className="way"><span className="branch-word">{word}</span>{children}</div>;

function AddDeed({ onAdd }: { onAdd: (type: ActionType) => void }) {
  const { triggers, mayCommand } = use(RuleContext);
  return (
    <Menu align="start" trigger={<button type="button" className="btn btn-quiet btn-small"><Plus size={15} aria-hidden />Action</button>}>
      {ACTIONS.map(({ group, items }) => (
        <div key={group} role="group" aria-label={group}>
          <p className="menu-title" aria-hidden>{group}</p>
          {items.filter(({ value }) => value !== "command" || mayCommand).map(({ value, label, icon, text, punishes }) => (
            <MenuItem key={value} icon={icon} disabled={(text && !hasText(triggers)) || (punishes && aboutPunishments(triggers))} onSelect={() => onAdd(value)}>{label}</MenuItem>
          ))}
        </div>
      ))}
    </Menu>
  );
}

function AddCheck({ label, onAdd }: { label: string; onAdd: (type: ConditionType) => void }) {
  const { triggers } = use(RuleContext);
  return (
    <Menu align="start" trigger={<button type="button" className="btn btn-quiet btn-small"><Plus size={15} aria-hidden />{label}</button>}>
      {CONDITIONS.map(({ group, items }) => (
        <div key={group} role="group" aria-label={group}>
          <p className="menu-title" aria-hidden>{group}</p>
          {items.map(({ value, label: name, text }) => <MenuItem key={value} disabled={text && !hasText(triggers)} onSelect={() => onAdd(value)}>{name}</MenuItem>)}
        </div>
      ))}
    </Menu>
  );
}

// Conditions ------------------------------------------------------------------------------------------------------

const CHECK_OPTIONS = CONDITIONS.flatMap(({ items }) => items).map(({ value, label }) => ({ value, label }));

function Amounts<T extends Amount>({ amounts, of, onChange }: { amounts: T[]; of: Partial<Record<Amount["key"], number>>; onChange: (key: T["key"], value: number | undefined) => void }) {
  return amounts.map(({ key, before, after, min, max, span }) => (
    <span key={key} className="amount">
      {before ? <span className="muted">{before}</span> : null}
      {span ? <HowLong label={before ?? "How long"} value={of[key]} max={max} onChange={(value) => onChange(key, value)} />
        : <NumberInput label={`${before ?? ""} ${after ?? ""}`.trim()} value={of[key]} min={min} max={max} onChange={(value) => onChange(key, value)} unit={after} />}
    </span>
  ));
}

/** A time that is kept in minutes, shown in the unit it was given in: 24 hours stay 24 hours while someone types. */
function HowLong({ value, max, label, onChange }: { value: number | undefined; max: number; label: string; onChange: (minutes: number | undefined) => void }) {
  const { locked } = use(RuleContext);
  const [picked, setPicked] = useState(() => unitOf(value ?? 0));
  const unit = value !== undefined && value % picked.minutes !== 0 ? unitOf(value) : picked;
  const count = value === undefined ? undefined : value / unit.minutes;
  return (
    <>
      <NumberInput label={label} value={count} min={1} max={Math.floor(max / unit.minutes)} onChange={(next) => onChange(next === undefined ? undefined : next * unit.minutes)} />
      <Choice label="Unit" value={unit.value} disabled={locked}
        options={UNITS.filter(({ minutes }) => minutes <= max).map(({ value: many, one }) => ({ value: many, label: count === 1 ? one : many }))}
        onChange={(next) => {
          const to = UNITS.find((one) => one.value === next)!;
          setPicked(to);
          if (count !== undefined) {
            onChange(Math.min(count, Math.floor(max / to.minutes)) * to.minutes);
          }
        }} />
    </>
  );
}

function CheckForm({ check, onChange, onRemove, depth }: { check: Check; onChange: (check: Check) => void; onRemove?: () => void; depth: number }) {
  const { triggers, tried, locked } = use(RuleContext);
  const kind = kindOf(check.type);
  const group = check.type === "all" || check.type === "any";
  const wrong = wrongCheck(check, triggers);
  const loud = wrong !== null && (tried || (kind.text && !hasText(triggers)));
  const put = (part: Partial<Check>) => onChange({ ...check, ...part });
  return (
    <div className="check-form" data-wrong={loud || undefined}>
      <div className="line gap-2">
        <span className="check-kind"><Choice<ConditionType> label="Condition" value={check.type} disabled={locked} options={CHECK_OPTIONS}
          onChange={(type) => onChange({ ...newCheck(type), key: check.key, not: check.not, ...(group && (type === "all" || type === "any") ? { of: check.of } : {}) })} /></span>
        <Tick checked={check.not ?? false} disabled={locked} onChange={(not) => put({ not })} label="Not" />
        {onRemove && !locked ? <button type="button" className="icon-btn" aria-label="Remove this condition" onClick={onRemove}><Trash2 size={16} aria-hidden /></button> : null}
      </div>
      {kind.amounts || kind.below ? (
        <div className="line gap-2">
          {kind.below ? <Choice<"above" | "below"> label="More or less" value={check.below ? "below" : "above"} disabled={locked} onChange={(next) => put({ below: next === "below" })}
            options={[{ value: "above", label: kind.below[0] }, { value: "below", label: kind.below[1] }]} /> : null}
          <Amounts amounts={kind.amounts ?? []} of={check} onChange={(key, value) => put({ [key]: value })} />
        </div>
      ) : null}
      {check.type === "count" && [...triggers].some((one) => !hasText([one]) || one === "command") ? (
        <Tick checked={check.sameDetail ?? false} disabled={locked} onChange={(on) => put({ sameDetail: on })} label="Only with the same detail" hint="For example kills of the same player." />
      ) : null}
      {check.type === "time" ? (
        <div className="stack gap-2">
          <div className="line gap-2"><span className="muted">Between</span><input type="time" className="input time-input" aria-label="From" value={check.from ?? ""} onChange={(event) => put({ from: event.target.value })} />
            <span className="muted">and</span><input type="time" className="input time-input" aria-label="To" value={check.to ?? ""} onChange={(event) => put({ to: event.target.value })} /><span className="muted small">server time</span></div>
          <Chips label="Days, all when none is chosen" value={new Set(check.values)} onChange={(days) => put({ values: DAYS.map(({ value }) => value).filter((day) => days.has(day)) })} options={DAYS} />
        </div>
      ) : null}
      {kind.values ? <Field label={kind.values.label} hint={kind.hint}><Lines values={check.values ?? []} placeholder={kind.values.placeholder} onChange={(values) => put({ values })} /></Field> : null}
      {kind.line ? <Field label={kind.line.label}><TextInput value={check.text ?? ""} onChange={(text) => put({ text })} placeholder={kind.line.placeholder} maxLength={300} spellCheck={false} className="mono" /></Field> : null}
      {kind.hint && !kind.values ? <p className="field-hint">{kind.hint}</p> : null}
      {group ? (
        <ul className="check-group">
          {check.of.map((one, index) => (
            <li key={one.key}><CheckForm check={one} depth={depth + 1} onChange={(next) => put({ of: check.of.map((old, at) => at === index ? next : old) })}
              onRemove={check.of.length > 1 ? () => put({ of: check.of.filter((old) => old !== one) }) : undefined} /></li>
          ))}
          {locked || depth >= DEEPEST ? null : <li><AddCheck label="Condition" onAdd={(type) => put({ of: [...check.of, newCheck(type)] })} /></li>}
        </ul>
      ) : null}
      {loud ? <p className="field-error" role="alert">{wrong}</p> : null}
    </div>
  );
}

/** One entry per line; empty lines are dropped when the field is left, not while typing. */
function Lines({ values, onChange, placeholder }: { values: string[]; onChange: (values: string[]) => void; placeholder: string }) {
  const [text, setText] = useState(values.join("\n"));
  return (
    <TextArea value={text} rows={2} placeholder={placeholder} spellCheck={false} onBlur={() => setText(values.join("\n"))} onChange={(next) => {
      setText(next);
      onChange(next.split("\n").map((line) => line.trim()).filter(Boolean));
    }} />
  );
}

// Actions ---------------------------------------------------------------------------------------------------------

function Deed({ action, onChange, menu }: { action: RuleAction; onChange: (action: RuleAction) => void; menu: ReactNode }) {
  const { triggers, reasons, tried, locked, mayCommand } = use(RuleContext);
  const kind = deedOf(action.type);
  const Icon = kind.icon;
  const wrong = wrongAction(action, triggers);
  const loud = wrong !== null && (tried || (kind.text && !hasText(triggers)) || (kind.punishes && aboutPunishments(triggers)));
  const options = ACTIONS.flatMap(({ items }) => items).filter(({ value }) => value !== "command" || mayCommand || action.type === "command").map(({ value, label, icon }) => ({ value, label, icon }));
  return (
    <div className="deed" data-wrong={loud || undefined}>
      <Icon size={17} className={kind.punishes ? "tone-critical" : "muted"} aria-hidden />
      <div className="grow stack gap-2">
        <div className="line gap-2">
          <span className="check-kind"><Choice<ActionType> label="Action" value={action.type} disabled={locked} onChange={(type) => onChange({ ...newAction(type), ...(deedOf(type).line && action.text ? { text: action.text } : {}) })} options={options} /></span>
          {kind.amounts ? <Amounts amounts={kind.amounts} of={action} onChange={(key, value) => onChange({ ...action, [key]: value })} /> : null}
          {action.type === "punish" ? (
            <span className="check-kind"><Choice label="Reason" placeholder="Choose a reason" value={action.reasonId ? String(action.reasonId) : null} disabled={locked} onChange={(id) => onChange({ ...action, reasonId: Number(id) })}
              options={reasons.filter(({ active, id }) => active || id === action.reasonId).map(({ id, name }) => ({ value: String(id), label: name }))} /></span>
          ) : null}
        </div>
        {kind.line ? <Field label={kind.line.label} aside={kind.line.needed ? undefined : "optional"}><TextInput value={action.text ?? ""} placeholder={kind.line.placeholder} maxLength={256} className={action.type === "command" ? "mono" : ""}
          onChange={(text) => onChange({ ...action, text: text || undefined })} /></Field> : null}
        {kind.hint ? <p className="field-hint">{kind.hint}</p> : null}
        {loud ? <p className="field-error" role="alert">{wrong}</p> : null}
      </div>
      {menu}
    </div>
  );
}
