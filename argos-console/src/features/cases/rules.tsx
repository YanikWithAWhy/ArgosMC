import { useQuery } from "@tanstack/react-query";
import { Check, ChevronDown } from "lucide-react";
import { useId, useMemo, useState } from "react";
import type { CaseDetail, PlannedPunishment, Reason } from "../../core/contract";
import { send } from "../../core/http";
import { levelText, plural } from "../../core/words";
import { Button } from "../../kit/button";
import { SearchInput } from "../../kit/field";
import { Reveal } from "../../kit/motion";
import { ReasonIcon } from "../../kit/reasonIcon";
import { Failure, Waiting } from "../../kit/state";

interface Props {
  detail: CaseDetail;
  codes: ReadonlySet<string>;
  setCodes: (codes: ReadonlySet<string>) => void;
  missing: boolean;
}

/** Which rules were broken: first those that fit the reports and flags of the case, the others one click away. */
export function Rules({ catalog, failed, ...rest }: Props & { catalog: Reason[] | undefined; failed: unknown }) {
  const active = useMemo(() => catalog?.filter((rule) => rule.active).toSorted((a, b) => orderOf(a) - orderOf(b)), [catalog]);
  return active ? <Choice {...rest} rules={active} /> : failed ? <Failure compact error={failed} /> : <Waiting lines={3} />;
}

const KINDS = ["BAN", "MUTE", "WARN"];
/** Rules that lead to the same kind of punishment stand together. */
const orderOf = ({ levels }: Reason) => KINDS.indexOf(levels[0]?.kind ?? "WARN");

/** Players report under these names; most of them are rules of the catalogue too. */
const RULE_OF: Record<string, string> = { name_or_skin: "inappropriate_name" };

/** What in this case speaks for a rule. Null when nothing does. */
function evidenceFor({ code, levels, anticheat }: Reason, { reports, flags }: CaseDetail): { text: string; named: boolean } | null {
  const about = (wanted: (category: string) => boolean) => reports.filter(({ category }) => wanted(category)).length;
  const named = about((category) => (RULE_OF[category] ?? category) === code);
  // A report about the chat does not say which rule it was, only that it was about talking.
  const chat = levels.some(({ kind }) => kind === "MUTE") ? about((category) => category === "chat") : 0;
  const fired = anticheat ? flags.reduce((sum, flag) => sum + flag.flags, 0) : 0;
  const found = [named ? plural(named, "report") : null, chat ? plural(chat, "chat report") : null, fired ? plural(fired, "flag") : null];
  const text = found.filter(Boolean).join(", ");
  return text ? { text, named: named > 0 } : null;
}

const MANY = 24;

function Choice({ detail, rules, codes, setCodes, missing }: Props & { rules: Reason[] }) {
  const list = useId();
  const [text, setText] = useState("");
  const [open, setOpen] = useState(false);
  const suggested = useMemo(() => rules
    .map((rule) => ({ rule, evidence: evidenceFor(rule, detail) }))
    .filter(({ evidence }) => evidence)
    .toSorted((a, b) => Number(b.evidence!.named) - Number(a.evidence!.named)), [rules, detail]);
  const fits = (code: string) => suggested.some(({ rule }) => rule.code === code);
  // Rules found in the list become cards when it closes, not while it is open, so nothing moves under the pointer.
  const [added, setAdded] = useState<readonly string[]>(() => [...codes].filter((code) => !fits(code)));
  const cards = [...suggested, ...rules.filter(({ code }) => added.includes(code) && !fits(code)).map((rule) => ({ rule, evidence: null }))];
  const others = rules.filter(({ code }) => !cards.some(({ rule }) => rule.code === code));
  const words = text.trim().toLowerCase();
  const shown = others.filter(({ name, code, description }) => codes.has(code) || `${name} ${code} ${description ?? ""}`.toLowerCase().includes(words));
  const listed = open || cards.length === 0;
  const next = useNext(detail.summary.id, rules);

  const flip = (code: string) => {
    const after = new Set(codes);
    if (!after.delete(code)) {
      after.add(code);
    }
    setCodes(after);
  };
  const toggle = () => {
    if (open) {
      setAdded([...added, ...others.filter(({ code }) => codes.has(code)).map(({ code }) => code)]);
      setText("");
    }
    setOpen(!open);
  };
  const box = (code: string) => <input type="checkbox" className="sr-only" checked={codes.has(code)} onChange={() => flip(code)} />;

  return (
    <fieldset className="breaches" data-invalid={missing || undefined}>
      <legend className="field-label">Which rules were broken?</legend>
      {cards.length ? (
        <div className="breach-cards">
          {cards.map(({ rule, evidence }) => (
            <label key={rule.code} className="breach" data-on={codes.has(rule.code) || undefined}>
              {box(rule.code)}
              <span className="breach-icon"><ReasonIcon icon={rule.icon} size={18} /></span>
              <span>
                <span className="strong breach-name">{rule.name}</span>
                <span className="small soft breach-name">{evidence?.text ?? "Added by you"}</span>
              </span>
              <span className="small soft breach-next">{next(rule)}</span>
              <span className="breach-box" aria-hidden>{codes.has(rule.code) ? <Check size={13} strokeWidth={3} /> : null}</span>
              {rule.description ? <span className="small muted breach-about">{rule.description}</span> : null}
            </label>
          ))}
        </div>
      ) : null}
      {cards.length && others.length ? (
        <Button tone="quiet" className="breach-more" icon={ChevronDown} aria-expanded={open} aria-controls={list} onClick={toggle}>
          {open ? "Hide the other rules" : `Another rule (${others.length})`}
        </Button>
      ) : null}
      <div id={list} className="breach-others">
        <Reveal show={listed}>
          {others.length > MANY ? <SearchInput label="Find a rule" value={text} onChange={setText} delay={0} /> : null}
          <div className="breach-rest">
            {shown.map((rule) => (
              <label key={rule.code} className="breach-row" data-on={codes.has(rule.code) || undefined}>
                {box(rule.code)}
                {codes.has(rule.code) ? <Check size={16} strokeWidth={2.75} aria-hidden /> : <ReasonIcon icon={rule.icon} />}
                <span>{rule.name}</span>
                <span className="small muted breach-next">{next(rule)}</span>
                {rule.description ? <span className="small muted breach-about">{rule.description}</span> : null}
              </label>
            ))}
          </div>
          {shown.length === 0 && others.length ? <p className="muted">No rule matches.</p> : null}
        </Reveal>
      </div>
      {missing ? <p className="field-error" role="alert">Choose at least one rule</p> : null}
    </fieldset>
  );
}

/** What each rule would lead to for this player, from the Core, so earlier offences count. Says nothing until that is known. */
function useNext(caseId: number, rules: Reason[]): (rule: Reason) => string | null {
  const reasons = rules.map(({ code }) => code);
  const { data } = useQuery({
    queryKey: ["cases", String(caseId), "next", reasons.join()],
    queryFn: () => send<PlannedPunishment[]>(`/cases/${caseId}/verdict/preview`, { reasons }),
    enabled: reasons.length > 0,
  });
  const offences = useMemo(() => new Map(data?.flatMap((one) => one.reasons.map((name, index) => [name, one.offences[index] ?? 1] as const))), [data]);
  return ({ name, levels }) => {
    const offence = offences.get(name);
    const level = offence === undefined ? undefined : levels[Math.min(offence, levels.length) - 1];
    return level ? levelText(level) : null;
  };
}
