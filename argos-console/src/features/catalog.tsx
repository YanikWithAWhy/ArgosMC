import { ArrowDown, ArrowUp, Pencil, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import type { Level, Reason, ReasonKind } from "../core/contract";
import { change, explain, send } from "../core/http";
import { useProof } from "../core/proof";
import { useAction, useCore } from "../core/query";
import { useSession } from "../core/session";
import { isoSeconds } from "../core/time";
import { levelText } from "../core/words";
import { Button, IconButton } from "../kit/button";
import { Page, Panel, Row, Table, Tag } from "../kit/data";
import { Choice, Field, NumberInput, SearchInput, TextArea, TextInput, Toggle } from "../kit/field";
import { AnimatePresence, m, settle } from "../kit/motion";
import { Sheet } from "../kit/overlay";
import { REASON_ICONS, ReasonIcon } from "../kit/reasonIcon";
import { Empty, Loaded, Note } from "../kit/state";

export function Catalog() {
  const query = useCore<Reason[]>("/catalog");
  const { may } = useSession();
  const [text, setText] = useState("");
  const [editing, setEditing] = useState<Reason | "new" | null>(null);
  const [open, setOpen] = useState(false);
  const mayEdit = may("catalog.edit");
  const edit = (which: Reason | "new") => { setEditing(which); setOpen(true); };
  const words = text.trim().toLowerCase();
  return (
    <Page title="Catalogue" tab="Catalogue" about="The rules players can break, and what each offence costs. Repeated offences move one step further."
      actions={mayEdit ? <Button tone="primary" icon={Plus} onClick={() => edit("new")}>Add reason</Button> : null}>
      <div className="filters"><SearchInput label="Find a reason" value={text} onChange={setText} delay={0} /></div>
      <Panel flush>
        <Loaded query={query} lines={10}>
          {(all) => {
            const reasons = all.filter(({ name, code, description }) => `${name} ${code} ${description ?? ""}`.toLowerCase().includes(words));
            return reasons.length ? (
              <Table label="Reasons" head={[{ key: "name", label: "Reason" }, { key: "steps", label: "Punishments in order" }, { key: "how", label: "Special" }, ...(mayEdit ? [{ key: "edit", label: "Change", hidden: true }] : [])]}>
                {reasons.map((reason) => (
                  <Row key={reason.id} data-off={!reason.active || undefined}>
                    <td className="reason-name">
                      <span className="mark strong"><ReasonIcon icon={reason.icon} />{reason.name}</span>
                      {reason.description ? <span className="small muted reason-about">{reason.description}</span> : null}
                    </td>
                    <td><Levels levels={reason.levels} /></td>
                    <td><span className="line gap-1">
                      {reason.active ? null : <Tag>Not in use</Tag>}
                      {reason.banWave ? <Tag tone="medium">Ban wave</Tag> : null}
                      {reason.anticheat ? <Tag>Cheating</Tag> : null}
                    </span></td>
                    {mayEdit ? <td className="num"><IconButton label={`Change ${reason.name}`} icon={Pencil} onClick={() => edit(reason)} /></td> : null}
                  </Row>
                ))}
              </Table>
            ) : <Empty title={all.length ? "No reason matches" : "The catalogue is empty"}>{all.length ? null : "Add the rules of your server, so verdicts can name them."}</Empty>;
          }}
        </Loaded>
      </Panel>
      <Sheet wide open={open} onClose={() => setOpen(false)} title={editing === "new" ? "Add a reason" : `Change ${editing?.name ?? ""}`}
        description={editing === "new" ? null : "Changes count for new verdicts. Punishments already given stay as they are."}>
        {editing ? <Editor key={editing === "new" ? "new" : editing.id} reason={editing === "new" ? null : editing} last={query.data?.at(-1)?.sortOrder ?? 0} onDone={() => setOpen(false)} /> : null}
      </Sheet>
    </Page>
  );
}

/** What each offence costs, in order. */
export function Levels({ levels }: { levels: Level[] }) {
  return <ol className="levels">{levels.map((level, index) => <li key={index} className={`level level-${level.kind.toLowerCase()}`}>{levelText(level)}</li>)}</ol>;
}

const UNITS = { MINUTE: { seconds: 60, label: "minutes" }, HOUR: { seconds: 3600, label: "hours" }, DAY: { seconds: 86_400, label: "days" }, FOREVER: { seconds: 0, label: "permanent" } };
type Unit = keyof typeof UNITS;
interface Step { key: number; kind: ReasonKind; amount: number | undefined; unit: Unit }

let nextKey = 1;
function stepOf({ kind, duration }: Level): Step {
  const key = nextKey++;
  if (duration === "permanent") {
    return { key, kind, amount: undefined, unit: "FOREVER" };
  }
  const seconds = duration ? isoSeconds(duration) ?? 0 : 0;
  const unit: Unit = seconds && seconds % 86_400 === 0 ? "DAY" : seconds && seconds % 3600 === 0 ? "HOUR" : seconds ? "MINUTE" : "DAY";
  return { key, kind, amount: seconds ? Math.round(seconds / UNITS[unit].seconds) : 7, unit };
}
function levelOf({ kind, amount, unit }: Step): Level {
  if (kind === "WARN") {
    return { kind, duration: null };
  }
  return { kind, duration: unit === "FOREVER" ? "permanent" : unit === "DAY" ? `P${amount}D` : `PT${amount}${unit === "HOUR" ? "H" : "M"}` };
}
const wrong = ({ kind, amount, unit }: Step) => kind !== "WARN" && unit !== "FOREVER" && !(amount && amount > 0);

export function Editor({ reason, last, onDone }: { reason: Reason | null; last: number; onDone: () => void }) {
  const { recent } = useProof();
  const [name, setName] = useState(reason?.name ?? "");
  const [code, setCode] = useState(reason?.code ?? "");
  const [codeTouched, setCodeTouched] = useState(reason !== null);
  const [icon, setIcon] = useState(reason?.icon ?? null);
  const [about, setAbout] = useState(reason?.description ?? "");
  const [order, setOrder] = useState<number | undefined>(reason?.sortOrder ?? last + 10);
  const [active, setActive] = useState(reason?.active ?? true);
  const [anticheat, setAnticheat] = useState(reason?.anticheat ?? false);
  const [banWave, setBanWave] = useState(reason?.banWave ?? false);
  const [steps, setSteps] = useState<Step[]>(() => (reason?.levels ?? [{ kind: "WARN", duration: null } as Level]).map(stepOf));
  const [tried, setTried] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const codeOk = /^[a-z0-9_]{2,32}$/.test(code);
  const save = useAction(() => {
    const body = { code, name: name.trim(), icon, levels: steps.map(levelOf), description: about.trim() || null, sortOrder: order ?? 0, active, anticheat, banWave };
    return recent(reason ? `Change the reason ${reason.name}` : "Add a reason", () => reason ? change(`/catalog/${reason.id}`, body) : send("/catalog", body));
  }, { done: reason ? "Reason saved" : "Reason added", refresh: ["/catalog"], then: onDone, failed: (error) => { setProblem(explain(error)); return true; } });
  const put = (key: number, next: Partial<Step>) => setSteps(steps.map((step) => step.key === key ? { ...step, ...next } : step));
  const shift = (index: number, by: number) => {
    const next = [...steps];
    const [moved] = next.splice(index, 1);
    next.splice(index + by, 0, moved!);
    setSteps(next);
  };
  return (
    <form className="stack gap-5" noValidate onSubmit={(event) => {
      event.preventDefault();
      setTried(true);
      setProblem(null);
      if (name.trim() && codeOk && !steps.some(wrong)) {
        save.mutate();
      }
    }}>
      <div className="pair">
        <Field label="Name" error={tried && !name.trim() ? "Give the reason a name" : null}>
          <TextInput value={name} maxLength={64} autoFocus={!reason} onChange={(next) => {
            setName(next);
            if (!codeTouched) {
              setCode(next.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_|_$/g, "").slice(0, 32));
            }
          }} />
        </Field>
        <Field label="Code" hint={reason ? "Cannot change, commands use it." : "Used in commands. Cannot change later."} error={tried && !codeOk ? "2 to 32 of a to z, 0 to 9 and _" : null}>
          <TextInput value={code} disabled={reason !== null} maxLength={32} spellCheck={false} autoCapitalize="off" className="mono" onChange={(next) => { setCodeTouched(true); setCode(next.toLowerCase()); }} />
        </Field>
      </div>
      <Field label="Description" aside="optional" hint="Staff see it when they choose the reason."><TextArea value={about} onChange={setAbout} rows={2} maxLength={500} /></Field>
      <fieldset className="plain">
        <legend className="field-label">Icon</legend>
        <div className="icon-grid">
          {Object.entries(REASON_ICONS).map(([key, Icon]) => (
            <button key={key} type="button" className="icon-btn" aria-label={key.replace(/[_-]/g, " ")} aria-pressed={icon === key} onClick={() => setIcon(icon === key ? null : key)}><Icon size={18} aria-hidden /></button>
          ))}
        </div>
      </fieldset>
      <fieldset className="plain">
        <legend className="field-label">Punishments in order</legend>
        <p className="field-hint">The first offence gets the first one. From the last one on, it stays the same.</p>
        <ol className="step-list">
          <AnimatePresence initial={false}>
            {steps.map((step, index) => (
              <m.li key={step.key} layout="position" initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }} transition={settle} className="step-edit">
                <span className="muted num">{index + 1}.</span>
                <Choice<ReasonKind> label={`Punishment ${index + 1}`} value={step.kind} onChange={(kind) => put(step.key, { kind })} options={[{ value: "WARN", label: "Warning" }, { value: "MUTE", label: "Mute" }, { value: "BAN", label: "Ban" }]} />
                {step.kind === "WARN" ? <span className="grow" /> : (
                  <span className="row grow">
                    {step.unit === "FOREVER" ? null : <NumberInput label="How long" value={step.amount} min={1} max={9999} onChange={(amount) => put(step.key, { amount })} />}
                    <Choice<Unit> label="Unit" value={step.unit} onChange={(unit) => put(step.key, { unit, amount: step.amount ?? 7 })} options={(Object.keys(UNITS) as Unit[]).map((unit) => ({ value: unit, label: UNITS[unit].label }))} />
                  </span>
                )}
                <span className="row gap-1">
                  <IconButton label="Move up" icon={ArrowUp} disabled={index === 0} onClick={() => shift(index, -1)} />
                  <IconButton label="Move down" icon={ArrowDown} disabled={index === steps.length - 1} onClick={() => shift(index, 1)} />
                  <IconButton label="Remove" icon={Trash2} disabled={steps.length === 1} onClick={() => setSteps(steps.filter(({ key }) => key !== step.key))} />
                </span>
                {tried && wrong(step) ? <p className="field-error step-error" role="alert">Say how long</p> : null}
              </m.li>
            ))}
          </AnimatePresence>
        </ol>
        <div><Button small icon={Plus} disabled={steps.length >= 10} onClick={() => setSteps([...steps, { ...(steps.at(-1) ?? stepOf({ kind: "BAN", duration: "P7D" })), key: nextKey++ }])}>Add punishment</Button></div>
      </fieldset>
      <Toggle checked={banWave} onChange={setBanWave} label="Wait for the ban wave" hint="Verdicts for this reason are carried out with the next wave." />
      <Toggle checked={anticheat} onChange={setAnticheat} label="Counts as cheating" hint="Verdicts for this reason count when Argos measures how reliable the anticheat checks are." />
      <Toggle checked={active} onChange={setActive} label="In use" hint="Reasons that are not in use cannot be chosen any more, but stay with old punishments." />
      <Field label="Position in lists" hint="Smaller numbers come first."><NumberInput value={order} onChange={setOrder} min={0} max={9999} /></Field>
      {problem ? <Note tone="critical">{problem}</Note> : null}
      <div className="line"><Button type="submit" tone="primary" busy={save.isPending}>{reason ? "Save reason" : "Add reason"}</Button><Button onClick={onDone}>Cancel</Button></div>
    </form>
  );
}
