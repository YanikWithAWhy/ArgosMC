import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowDown, ArrowLeft, ArrowUp, GitBranch, Plus, Trash2, Zap } from "lucide-react";
import { useState, type FormEvent, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { del, get, post, put } from "../../../api/client";
import { useCatalog } from "../../../api/queries";
import type {
  PanoptesAction, PanoptesActionType, PanoptesBlock, PanoptesCondition, PanoptesConditionType, PanoptesOverview,
  PanoptesRule, PanoptesTrigger,
} from "../../../api/types";
import { useSession } from "../../../session/session";
import { ErrorNote, Loading } from "../../../ui/bits";
import { Button } from "../../../ui/Button";
import { Field, Input } from "../../../ui/Field";
import { Toggle } from "../../../ui/Toggle";
import {
  ACTIONS, CONDITIONS, DAYS, GAME_MODES, MAX_SPAN_MINUTES, newAction, newCondition, PANOPTES_KEY, SPAN_UNITS, spanUnit,
  DETAIL_OF, PUNISHING_ACTIONS, PUNISHMENT_TRIGGERS, TEXT_CONDITIONS, TEXT_TRIGGERS, TRIGGER_NAMES, TRIGGERS, usesCommand,
} from "./model";


/** Where a rule is set up: what it waits for, then its blocks, if by if, down to what it does. */
export default function RuleEditorPage() {
  const { id } = useParams();
  const { can } = useSession();
  const overview = useQuery({ queryKey: PANOPTES_KEY, queryFn: () => get<PanoptesOverview>("/panoptes"),
    enabled: can("cases.view") });
  if (overview.isPending) {
    return <Loading />;
  }
  if (overview.isError) {
    return <ErrorNote error={overview.error} />;
  }
  const rule = id === "new" ? null : overview.data.rules.find((entry) => String(entry.id) === id);
  if (rule === undefined) {
    return <p className="text-ink-2">This rule does not exist. <Link className="link" to="/manage/panoptes">Back to Panoptes</Link></p>;
  }
  if (!overview.data.mayManage) {
    return <p className="text-ink-2">Your role may not change Panoptes’ rules.</p>;
  }
  return <RuleForm key={id} rule={rule} mayCommand={overview.data.mayCommand} />;
}

/** The editor works on groups: a single condition is a group of one, and is saved as itself again. */
function toGroup(condition: PanoptesCondition): PanoptesCondition {
  return (condition.type === "all" || condition.type === "any") && !condition.not ? condition
    : { type: "all", of: [condition] };
}

function forEditing(blocks: PanoptesBlock[]): PanoptesBlock[] {
  return blocks.map((block) => block.if ? {
    if: toGroup(block.if), then: forEditing(block.then ?? []), else: forEditing(block.else ?? []),
  } : { do: block.do });
}

function simplify(condition: PanoptesCondition): PanoptesCondition {
  if (condition.type !== "all" && condition.type !== "any") {
    return condition;
  }
  const of = (condition.of ?? []).map(simplify);
  return of.length === 1 && !condition.not ? of[0]! : { ...condition, of };
}

function forSaving(blocks: PanoptesBlock[]): PanoptesBlock[] {
  return blocks.map((block) => block.if ? {
    if: simplify(block.if), then: forSaving(block.then ?? []), else: forSaving(block.else ?? []),
  } : { do: block.do });
}

/** Shared by every block of the form. */
interface Context {
  text: boolean;
  /** The rule's triggers, for what the detail condition compares */
  triggers: PanoptesTrigger[];
  /** The rule waits for punishments, so it may not punish itself */
  punishments: boolean;
  mayCommand: boolean;
  reasons: { id: number; name: string }[];
}

function RuleForm({ rule, mayCommand }: { rule: PanoptesRule | null; mayCommand: boolean }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const catalog = useCatalog();
  const [name, setName] = useState(rule?.name ?? "");
  const [triggers, setTriggers] = useState<PanoptesTrigger[]>(rule?.triggers ?? ["chat", "private"]);
  const [blocks, setBlocks] = useState<PanoptesBlock[]>(forEditing(rule?.blocks ?? [
    { if: { type: "words" }, then: [{ do: { type: "block" } }], else: [] },
  ]));
  const [testMode, setTestMode] = useState(rule?.testMode ?? true);
  const [enabled, setEnabled] = useState(rule?.enabled ?? true);
  const done = (next: PanoptesOverview) => {
    client.setQueryData(PANOPTES_KEY, next);
    void navigate("/manage/panoptes");
  };
  const save = useMutation({
    mutationFn: () => {
      const body = { name, triggers, blocks: forSaving(blocks), testMode, enabled };
      return rule ? put<PanoptesOverview>(`/panoptes/rules/${rule.id}`, body) : post<PanoptesOverview>("/panoptes/rules", body);
    },
    onSuccess: done,
  });
  const remove = useMutation({ mutationFn: () => del<PanoptesOverview>(`/panoptes/rules/${rule!.id}`), onSuccess: done });
  const context: Context = {
    text: triggers.some((trigger) => TEXT_TRIGGERS.includes(trigger)),
    triggers,
    punishments: triggers.some((trigger) => PUNISHMENT_TRIGGERS.includes(trigger)),
    mayCommand,
    reasons: (catalog.data ?? []).filter((reason) => reason.active),
  };
  const locked = !mayCommand && usesCommand(blocks);
  function toggle(trigger: PanoptesTrigger) {
    setTriggers((current) => current.includes(trigger) ? current.filter((entry) => entry !== trigger)
      : [...current, trigger]);
  }
  function onSubmit(event: FormEvent) {
    event.preventDefault();
    save.mutate();
  }
  return (
    <form onSubmit={onSubmit} className="flex flex-col gap-8">
      <div className="flex flex-col gap-3">
        <Link to="/manage/panoptes" className="flex w-fit items-center gap-1.5 text-[0.875rem] text-ink-2 no-underline hover:text-ink">
          <ArrowLeft aria-hidden className="size-4" /> Panoptes
        </Link>
        <h2 className="text-[1.25rem]">{rule ? `Rule “${rule.name}”` : "New rule"}</h2>
        <Field label="Name" className="max-w-md">
          <Input value={name} onChange={(event) => setName(event.target.value)} maxLength={64} required autoFocus={!rule} />
        </Field>
      </div>

      <fieldset className="m-0 flex flex-col gap-3 border-0 p-0">
        <legend className="mb-1 text-[1rem] font-semibold">Triggers</legend>
        <p className="text-[0.875rem] text-ink-3">The rule runs when one of these happens to a player.</p>
        <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
          {TRIGGERS.map((trigger) => {
            const on = triggers.includes(trigger.value);
            return (
              <label key={trigger.value} className={`flex cursor-pointer items-start gap-2.5 rounded-md border px-3 py-2
                ${on ? "border-teal bg-teal-soft/60" : "border-line hover:bg-surface-2"}`}>
                <input type="checkbox" checked={on} onChange={() => toggle(trigger.value)} className="mt-1 accent-[var(--teal)]" />
                <span className="flex flex-col">
                  <span className="font-medium">{trigger.label}</span>
                  <span className="text-xs text-ink-3">{trigger.hint}</span>
                </span>
              </label>
            );
          })}
        </div>
      </fieldset>

      <section className="flex flex-col gap-3" aria-labelledby="rule-then">
        <h3 id="rule-then" className="text-[1rem] font-semibold">Then</h3>
        <p className="max-w-[72ch] text-[0.875rem] text-ink-3">
          The blocks run from top to bottom. An <em>if</em> runs the blocks under it when its conditions hold, and the blocks
          under <em>otherwise</em> when they do not; every action reached is done. When several rules decide about one
          text, the strongest wins: remind, censor, block, shadow block.
          {context.text ? null : " Conditions about the text need a trigger with a text, such as a chat message."}
        </p>
        <BlockList blocks={blocks} onChange={setBlocks} context={context} depth={0} />
      </section>

      <div className="flex max-w-xl flex-col gap-1">
        <Toggle label="Production mode" on={!testMode}
          onChange={(production) => setTestMode(!production)}
          hint={testMode ? "Only records the rule’s actions, without carrying them out. Check the catches, then switch to production."
            : "The rule acts on players."} />
        <Toggle label="Rule active" on={enabled} onChange={setEnabled}
          hint={enabled ? "The game servers run the rule." : "The rule is saved but does not run."} />
      </div>

      {locked ? <p className="text-[0.875rem] text-danger">This rule runs commands, and your role cannot set those up.</p> : null}
      {save.isError ? <ErrorNote error={save.error} /> : null}
      {remove.isError ? <ErrorNote error={remove.error} /> : null}
      <div className="flex flex-wrap items-center gap-2 border-t border-line pt-4">
        <Button type="submit" variant="primary" pending={save.isPending} disabled={triggers.length === 0 || locked}>
          {rule ? "Save rule" : "Add rule"}
        </Button>
        <Link to="/manage/panoptes" className="px-3 text-ink-2">Cancel</Link>
        {rule ? (
          <Button variant="quiet" className="ml-auto" pending={remove.isPending} disabled={locked}
            icon={<Trash2 aria-hidden className="size-4" />} onClick={() => remove.mutate()}>
            Delete rule
          </Button>
        ) : null}
      </div>
    </form>
  );
}

function replace<T>(items: T[], index: number, next: T): T[] {
  return items.map((item, position) => position === index ? next : item);
}

function move<T>(items: T[], index: number, by: number): T[] {
  const to = index + by;
  if (to < 0 || to >= items.length) {
    return items;
  }
  const next = [...items];
  [next[index], next[to]] = [next[to]!, next[index]!];
  return next;
}

function BlockList({ blocks, onChange, context, depth }: {
  blocks: PanoptesBlock[];
  onChange: (next: PanoptesBlock[]) => void;
  context: Context;
  depth: number;
}) {
  return (
    <div className="flex flex-col gap-2">
      {blocks.length === 0 ? <p className="text-[0.8125rem] text-ink-3">Nothing here yet.</p> : null}
      {blocks.map((block, index) => (
        <BlockItem key={index} block={block} context={context} depth={depth}
          onChange={(next) => onChange(replace(blocks, index, next))}
          onRemove={() => onChange(blocks.filter((_, position) => position !== index))}
          onMove={index > 0 || index < blocks.length - 1 ? (by) => onChange(move(blocks, index, by)) : undefined}
          first={index === 0} last={index === blocks.length - 1} />
      ))}
      <div className="flex flex-wrap gap-1">
        {depth < 7 ? (
          <Button size="sm" variant="quiet" icon={<GitBranch aria-hidden className="size-4" />}
            onClick={() => onChange([...blocks, { if: { type: "all", of: [newCondition(context.text ? "words" : "count")] }, then: [], else: [] }])}>
            Add an if
          </Button>
        ) : null}
        <Button size="sm" variant="quiet" icon={<Zap aria-hidden className="size-4" />}
          onClick={() => onChange([...blocks, { do: newAction(context.text ? "block" : "notify") }])}>
          Add an action
        </Button>
      </div>
    </div>
  );
}

function BlockTools({ onMove, onRemove, first, last, label }: {
  onMove?: (by: number) => void;
  onRemove: () => void;
  first: boolean;
  last: boolean;
  label: string;
}) {
  return (
    <span className="ml-auto flex shrink-0 gap-0.5">
      {onMove ? (
        <>
          <Button size="sm" variant="quiet" disabled={first} onClick={() => onMove(-1)} title="Move up"
            icon={<ArrowUp aria-hidden className="size-4" />}><span className="sr-only">Move {label} up</span></Button>
          <Button size="sm" variant="quiet" disabled={last} onClick={() => onMove(1)} title="Move down"
            icon={<ArrowDown aria-hidden className="size-4" />}><span className="sr-only">Move {label} down</span></Button>
        </>
      ) : null}
      <Button size="sm" variant="quiet" onClick={onRemove} title="Remove"
        icon={<Trash2 aria-hidden className="size-4" />}><span className="sr-only">Remove {label}</span></Button>
    </span>
  );
}

function BlockItem({ block, onChange, onRemove, onMove, first, last, context, depth }: {
  block: PanoptesBlock;
  onChange: (next: PanoptesBlock) => void;
  onRemove: () => void;
  onMove?: (by: number) => void;
  first: boolean;
  last: boolean;
  context: Context;
  depth: number;
}) {
  const tools = { onRemove, onMove, first, last };
  if (block.do) {
    return (
      <div className="flex flex-wrap items-center gap-2 rounded-md border border-line bg-surface px-3 py-2">
        <span className="flex items-center gap-1.5 text-[0.8125rem] font-semibold text-bronze">
          <Zap aria-hidden className="size-4" /> Do
        </span>
        <ActionEditor action={block.do} context={context} onChange={(action) => onChange({ do: action })} />
        <BlockTools {...tools} label="this action" />
      </div>
    );
  }
  const elseBlocks = block.else ?? [];
  return (
    <div className={`branch branch-${depth % 4} flex flex-col gap-2 rounded-md px-3 py-2.5`}>
      <div className="flex flex-wrap items-start gap-2">
        <span className="branch-label mt-1.5 flex items-center gap-1.5 text-[0.8125rem] font-semibold">
          <GitBranch aria-hidden className="size-4" /> If
        </span>
        <div className="min-w-0 flex-1">
          <ConditionGroup condition={block.if!} context={context} root
            onChange={(condition) => onChange({ ...block, if: condition })} />
        </div>
        <BlockTools {...tools} label="this if" />
      </div>
      <Branch label="then">
        <BlockList blocks={block.then ?? []} context={context} depth={depth + 1}
          onChange={(then) => onChange({ ...block, then })} />
      </Branch>
      {elseBlocks.length > 0 ? (
        <Branch label="otherwise">
          <BlockList blocks={elseBlocks} context={context} depth={depth + 1}
            onChange={(otherwise) => onChange({ ...block, else: otherwise })} />
        </Branch>
      ) : (
        <div className="pl-6">
          <Button size="sm" variant="quiet" icon={<Plus aria-hidden className="size-4" />} onClick={() => onChange({ ...block, else: [{ do: newAction(context.text ? "warn" : "notify") }] })}>
            Add otherwise
          </Button>
        </div>
      )}
    </div>
  );
}

function Branch({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="branch-line ml-2 flex flex-col gap-1.5 border-l-2 pl-4">
      <span className="text-[0.75rem] font-semibold text-ink-3">{label}</span>
      {children}
    </div>
  );
}

function ConditionGroup({ condition, onChange, onRemove, context, root = false }: {
  condition: PanoptesCondition;
  onChange: (next: PanoptesCondition) => void;
  onRemove?: () => void;
  context: Context;
  root?: boolean;
}) {
  const of = condition.of ?? [];
  const set = (next: PanoptesCondition[]) => onChange({ ...condition, of: next });
  return (
    <div className={`flex flex-col gap-1.5 ${root ? "" : "rounded-md border border-dashed border-line-strong p-2"}`}>
      {of.length > 1 || !root ? (
        <div className="flex flex-wrap items-center gap-2 text-[0.8125rem]">
          {!root ? <NotToggle not={condition.not} onChange={(not) => onChange({ ...condition, not })} /> : null}
          <select className="field w-auto py-1" aria-label="Combination of the conditions" value={condition.type}
            onChange={(event) => onChange({ ...condition, type: event.target.value as "all" | "any" })}>
            <option value="all">all of these hold</option>
            <option value="any">any of these holds</option>
          </select>
          {onRemove ? (
            <Button size="sm" variant="quiet" className="ml-auto" onClick={onRemove} title="Remove group"
              icon={<Trash2 aria-hidden className="size-4" />}><span className="sr-only">Remove this group</span></Button>
          ) : null}
        </div>
      ) : null}
      {of.map((entry, index) => entry.type === "all" || entry.type === "any" ? (
        <ConditionGroup key={index} condition={entry} context={context}
          onChange={(next) => set(replace(of, index, next))}
          onRemove={() => set(of.filter((_, position) => position !== index))} />
      ) : (
        <ConditionRow key={index} condition={entry} context={context} removable={of.length > 1}
          onChange={(next) => set(replace(of, index, next))}
          onRemove={() => set(of.filter((_, position) => position !== index))} />
      ))}
      <div className="flex flex-wrap gap-1">
        <Button size="sm" variant="quiet" icon={<Plus aria-hidden className="size-4" />}
          onClick={() => set([...of, newCondition(context.text ? "words" : "count")])}>
          {of.length === 1 && root ? "And another condition" : "Add a condition"}
        </Button>
        <Button size="sm" variant="quiet" icon={<Plus aria-hidden className="size-4" />}
          onClick={() => set([...of, { type: condition.type === "all" ? "any" : "all", of: [newCondition(context.text ? "words" : "count")] }])}>
          Add a group
        </Button>
      </div>
    </div>
  );
}

function NotToggle({ not, onChange }: { not?: boolean; onChange: (not: boolean) => void }) {
  return (
    <button type="button" aria-pressed={Boolean(not)} onClick={() => onChange(!not)}
      title={not ? "Holds when this does not" : "Invert: true when this is not"}
      className={`rounded px-1.5 py-0.5 text-xs font-semibold ${not ? "bg-danger text-white" : "border border-line-strong text-ink-3 hover:text-ink"}`}>
      not
    </button>
  );
}

const GROUPS = ["Text", "Count and time", "Player", "Place and event"] as const;

function ConditionRow({ condition, onChange, onRemove, removable, context }: {
  condition: PanoptesCondition;
  onChange: (next: PanoptesCondition) => void;
  onRemove: () => void;
  removable: boolean;
  context: Context;
}) {
  const textMissing = TEXT_CONDITIONS.has(condition.type as never) && !context.text;
  return (
    <div className="flex flex-wrap items-center gap-2 text-[0.875rem]">
      <NotToggle not={condition.not} onChange={(not) => onChange({ ...condition, not })} />
      <select className={`field w-auto py-1 ${textMissing ? "border-danger" : ""}`} aria-label="Condition"
        value={condition.type}
        onChange={(event) => onChange({ ...newCondition(event.target.value as PanoptesConditionType), not: condition.not })}>
        {GROUPS.map((group) => (
          <optgroup key={group} label={group}>
            {CONDITIONS.filter((entry) => entry.group === group).map((entry) => (
              <option key={entry.value} value={entry.value} disabled={entry.text && !context.text}>{entry.label}</option>
            ))}
          </optgroup>
        ))}
      </select>
      <ConditionParams condition={condition} onChange={onChange} />
      {condition.type === "detail" ? <DetailMeaning triggers={context.triggers} /> : null}
      {removable ? (
        <Button size="sm" variant="quiet" className="ml-auto" onClick={onRemove} title="Remove condition"
          icon={<Trash2 aria-hidden className="size-4" />}><span className="sr-only">Remove this condition</span></Button>
      ) : null}
    </div>
  );
}

function NumberInput({ value, onChange, min, max, label }: {
  value: number | undefined;
  onChange: (value: number) => void;
  min: number;
  max: number;
  label: string;
}) {
  return (
    <input type="number" className="field w-[4.5rem] py-1" aria-label={label} min={min} max={max} value={value ?? ""}
      onChange={(event) => onChange(Number(event.target.value))} />
  );
}

/** A time span as a number and a unit, from minutes to weeks; kept in minutes. */
function SpanInput({ minutes, onChange }: { minutes: number; onChange: (minutes: number) => void }) {
  const [unit, setUnit] = useState<number>(spanUnit(minutes).minutes);
  // A span that is no whole number of the chosen unit, e.g. after the rule was loaded, shows in its own unit.
  const shown = minutes % unit === 0 ? unit : spanUnit(minutes).minutes;
  const amount = minutes / shown;
  const max = Math.floor(MAX_SPAN_MINUTES / shown);
  return (
    <>
      <input type="number" className="field w-[4.5rem] py-1" aria-label="Time span" min={1} max={max} value={amount}
        onChange={(event) => onChange(Math.min(MAX_SPAN_MINUTES, Math.max(1, Number(event.target.value)) * shown))} />
      <select className="field w-auto py-1" aria-label="Unit of the time span" value={shown}
        onChange={(event) => {
          const next = Number(event.target.value);
          setUnit(next);
          onChange(Math.min(MAX_SPAN_MINUTES, amount * next));
        }}>
        {[...SPAN_UNITS].reverse().map((entry) => (
          <option key={entry.minutes} value={entry.minutes}>{amount === 1 ? entry.one : entry.many}</option>
        ))}
      </select>
    </>
  );
}

/** A comma separated list, kept as typed until it is used. */
function ValuesInput({ values, onChange, label, placeholder }: {
  values: string[] | undefined;
  onChange: (values: string[]) => void;
  label: string;
  placeholder?: string;
}) {
  const [typed, setTyped] = useState((values ?? []).join(", "));
  const parse = (value: string) => value.split(",").map((entry) => entry.trim()).filter(Boolean);
  // What was typed, as long as it still says the same; after blocks moved, the values.
  const text = JSON.stringify(parse(typed)) === JSON.stringify(values ?? []) ? typed : (values ?? []).join(", ");
  return (
    <input className="field min-w-[12rem] flex-1 py-1" aria-label={label} value={text} placeholder={placeholder}
      onChange={(event) => {
        setTyped(event.target.value);
        onChange(parse(event.target.value));
      }} />
  );
}

function BelowSelect({ below, onChange }: { below?: boolean; onChange: (below: boolean) => void }) {
  return (
    <select className="field w-auto py-1" aria-label="Less or more" value={below ? "below" : "atLeast"}
      onChange={(event) => onChange(event.target.value === "below")}>
      <option value="below">less than</option>
      <option value="atLeast">at least</option>
    </select>
  );
}

/** What the detail is for the rule's triggers; a trigger without one never matches the detail condition. */
function DetailMeaning({ triggers }: { triggers: PanoptesTrigger[] }) {
  const meant = triggers.flatMap((trigger) => DETAIL_OF[trigger] ? [`${TRIGGER_NAMES[trigger]}: ${DETAIL_OF[trigger]}`] : []);
  return (
    <span className="basis-full text-[0.8125rem] text-ink-3">
      {meant.length === 0 ? "None of this rule's triggers has a detail, so this never holds." : `The detail is, for ${meant.join("; ")}.`}
    </span>
  );
}

function ConditionParams({ condition, onChange }: { condition: PanoptesCondition; onChange: (next: PanoptesCondition) => void }) {
  const set = (change: Partial<PanoptesCondition>) => onChange({ ...condition, ...change });
  const muted = "text-ink-3";
  switch (condition.type) {
    case "contains":
      return <ValuesInput values={condition.values} onChange={(values) => set({ values })} label="Words"
        placeholder="noob, ez, …" />;
    case "pattern":
      return <input className="field min-w-[12rem] flex-1 py-1 font-mono text-[0.8125rem]" aria-label="Pattern"
        value={condition.text ?? ""} spellCheck={false} placeholder="discord\.gg/\w+"
        onChange={(event) => set({ text: event.target.value })} />;
    case "caps":
      return <><NumberInput label="Percent of capitals" min={50} max={100} value={condition.percent} onChange={(percent) => set({ percent })} />
        <span className={muted}>% or more, from</span>
        <NumberInput label="Letters" min={1} max={500} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>letters</span></>;
    case "repeat":
      return <><NumberInput label="Times" min={2} max={50} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>times within</span>
        <NumberInput label="Seconds" min={1} max={3600} value={condition.seconds} onChange={(seconds) => set({ seconds })} />
        <span className={muted}>s</span></>;
    case "flood":
      return <><span className={muted}>more than</span>
        <NumberInput label="Texts" min={1} max={100} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>within</span>
        <NumberInput label="Seconds" min={1} max={3600} value={condition.seconds} onChange={(seconds) => set({ seconds })} />
        <span className={muted}>s</span></>;
    case "length":
      return <><NumberInput label="Characters" min={1} max={10000} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>characters or more</span></>;
    case "count":
      return <><span className={muted}>at least</span>
        <NumberInput label="Times" min={1} max={1000} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>times within</span>
        <SpanInput minutes={condition.minutes ?? 10} onChange={(minutes) => set({ minutes })} />
        <label className="flex items-center gap-1.5 text-[0.875rem] text-ink-2"
          title="Only times with the same detail count, e.g. kills of the same victim or flags of the same check">
          <input type="checkbox" checked={condition.sameDetail ?? false}
            onChange={(event) => set({ sameDetail: event.target.checked || undefined })} className="accent-[var(--teal)]" />
          same detail only
        </label></>;
    case "time":
      return <><span className={muted}>from</span>
        <input type="time" className="field w-auto py-1" aria-label="From" value={condition.from ?? ""}
          onChange={(event) => set({ from: event.target.value })} />
        <span className={muted}>to</span>
        <input type="time" className="field w-auto py-1" aria-label="To" value={condition.to ?? ""}
          onChange={(event) => set({ to: event.target.value })} />
        <span className="flex flex-wrap gap-1" role="group" aria-label="Days, none for every day">
          {DAYS.map((day) => {
            const on = condition.values?.includes(day) ?? false;
            return (
              <button key={day} type="button" aria-pressed={on}
                onClick={() => set({ values: on ? condition.values!.filter((entry) => entry !== day) : [...(condition.values ?? []), day] })}
                className={`rounded px-1.5 py-0.5 text-xs font-semibold ${on ? "bg-teal text-on-teal" : "border border-line-strong text-ink-3"}`}>
                {day.slice(0, 2)}
              </button>
            );
          })}
        </span></>;
    case "playtime":
      return <><span className={muted}>played</span><BelowSelect below={condition.below} onChange={(below) => set({ below })} />
        <NumberInput label="Hours" min={0} max={100000} value={condition.hours} onChange={(hours) => set({ hours })} />
        <span className={muted}>hours in the network</span></>;
    case "first_seen":
      return <><BelowSelect below={condition.below} onChange={(below) => set({ below })} />
        <NumberInput label="Hours" min={0} max={100000} value={condition.hours} onChange={(hours) => set({ hours })} />
        <span className={muted}>hours ago</span></>;
    case "punishments":
      return <><NumberInput label="Punishments" min={1} max={1000} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>or more within</span>
        <NumberInput label="Days" min={1} max={365} value={condition.days} onChange={(days) => set({ days })} />
        <span className={muted}>days</span></>;
    case "reports":
      return <><NumberInput label="Open cases" min={1} max={100} value={condition.count} onChange={(count) => set({ count })} />
        <span className={muted}>or more</span></>;
    case "banned_alt":
      return <><span className={muted}>at least</span>
        <NumberInput label="Banned accounts" min={1} max={10} value={condition.count ?? 1} onChange={(count) => set({ count })} />
        <span className={muted}>banned accounts on the same connection</span></>;
    case "permission":
      return <input className="field min-w-[12rem] flex-1 py-1 font-mono text-[0.8125rem]" aria-label="Permission"
        value={condition.text ?? ""} spellCheck={false} placeholder="argos.panoptes.links"
        onChange={(event) => set({ text: event.target.value })} />;
    case "server":
      return <ValuesInput values={condition.values} onChange={(values) => set({ values })} label="Servers" placeholder="lobby, survival" />;
    case "world":
      return <ValuesInput values={condition.values} onChange={(values) => set({ values })} label="Worlds" placeholder="world, world_nether" />;
    case "detail":
      return <ValuesInput values={condition.values} onChange={(values) => set({ values })} label="Details"
        placeholder="Fly, Steve, creative, tpa" />;
    case "gamemode":
      return (
        <span className="flex flex-wrap gap-1" role="group" aria-label="Game modes">
          {GAME_MODES.map((mode) => {
            const on = condition.values?.includes(mode) ?? false;
            return (
              <button key={mode} type="button" aria-pressed={on}
                onClick={() => set({ values: on ? condition.values!.filter((entry) => entry !== mode) : [...(condition.values ?? []), mode] })}
                className={`rounded px-1.5 py-0.5 text-xs font-semibold ${on ? "bg-teal text-on-teal" : "border border-line-strong text-ink-3"}`}>
                {mode}
              </button>
            );
          })}
        </span>
      );
    default:
      return null;
  }
}

function ActionEditor({ action, onChange, context }: {
  action: PanoptesAction;
  onChange: (next: PanoptesAction) => void;
  context: Context;
}) {
  const set = (change: Partial<PanoptesAction>) => onChange({ ...action, ...change });
  const muted = "text-[0.875rem] text-ink-3";
  const hint = ACTIONS.find((entry) => entry.value === action.type)?.hint;
  const textInput = (label: string, placeholder: string, required = false) => (
    <input className="field min-w-[14rem] flex-1 py-1" aria-label={label} value={action.text ?? ""} maxLength={256}
      placeholder={placeholder} required={required} onChange={(event) => set({ text: event.target.value || undefined })} />
  );
  return (
    <>
      <select className="field w-auto py-1" aria-label="Action" value={action.type} title={hint}
        onChange={(event) => onChange(newAction(event.target.value as PanoptesActionType))}>
        {ACTIONS.map((entry) => (
          <option key={entry.value} value={entry.value}
            disabled={entry.value === "command" && !context.mayCommand && action.type !== "command"
              || context.punishments && PUNISHING_ACTIONS.includes(entry.value) && action.type !== entry.value}>
            {entry.label}
          </option>
        ))}
      </select>
      {action.type === "warn" ? textInput("Reminder", "Reminder for the player (optional)") : null}
      {action.type === "block" ? textInput("Reason", "Shown to the player (optional)") : null}
      {action.type === "message" ? textInput("Message", "&eHello %player%, …", true) : null}
      {action.type === "notify" ? textInput("Note for staff", "Note for staff (optional)") : null}
      {action.type === "kick" ? textInput("Reason", "Reason for the player (optional, else the rule's name)") : null}
      {action.type === "mute" ? (
        <><span className={muted}>for</span>
          <NumberInput label="Minutes" min={1} max={60} value={action.minutes ?? 10} onChange={(minutes) => set({ minutes })} />
          <span className={muted}>min</span>
          {textInput("Reason", "Reason for the player (optional)")}</>
      ) : null}
      {context.punishments && PUNISHING_ACTIONS.includes(action.type) ? (
        <span className="text-[0.8125rem] text-p1">A rule on punishments cannot punish, kick or mute.</span>
      ) : null}
      {action.type === "command" ? (
        <input className="field min-w-[14rem] flex-1 py-1 font-mono text-[0.8125rem]" aria-label="Command"
          value={action.text ?? ""} maxLength={256} required disabled={!context.mayCommand} placeholder="warn %player% Spam"
          onChange={(event) => set({ text: event.target.value })} />
      ) : null}
      {action.type === "slow" ? (
        <><span className={muted}>every</span>
          <NumberInput label="Seconds between texts" min={1} max={600} value={action.seconds} onChange={(seconds) => set({ seconds })} />
          <span className={muted}>s for</span>
          <NumberInput label="Minutes" min={1} max={1440} value={action.minutes} onChange={(minutes) => set({ minutes })} />
          <span className={muted}>min</span></>
      ) : null}
      {action.type === "punish" ? (
        <select className="field w-auto py-1" aria-label="Reason" required value={action.reasonId ?? ""}
          onChange={(event) => set({ reasonId: event.target.value ? Number(event.target.value) : null })}>
          <option value="">Reason…</option>
          {context.reasons.map((reason) => <option key={reason.id} value={reason.id}>{reason.name}</option>)}
        </select>
      ) : null}
      {["censor", "shadow", "open_case", "reset_count", "stop", "record"].includes(action.type)
        ? <span className="text-[0.8125rem] text-ink-3">{hint}</span> : null}
    </>
  );
}
