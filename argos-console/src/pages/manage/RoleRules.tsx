import { useId, type ReactNode } from "react";
import type { Permission, RankRule, RoleRules } from "../../api/types";
import { Unfold } from "../../ui/Unfold";

/*
 * The rules a role weighs its permissions by, each shown under the permission it belongs to once that is on. The
 * Core offers only these choices per rule, see dev.argos.core.staff.RoleRules.
 */

/** What the editor changes: the role's permissions, its rules, and whether permanent bans wait for a second person. */
export interface RuleDraft {
  permissions: Set<Permission>;
  rules: RoleRules;
  secondApproval: boolean;
}

export interface RuleProps {
  draft: RuleDraft;
  setRules: (rules: RoleRules) => void;
  setSecondApproval: (on: boolean) => void;
  /** Manager's rules cannot be changed */
  locked: boolean;
}

type RankKey = "correctOthers" | "revoke" | "handTo" | "takeOverFrom" | "punishStaff" | "approvedBy";
type FlagKey = "revokeOwnAnytime" | "decideUnassigned" | "answerOwnAppeals";

const RANKS: Record<RankKey, { label: string; hint: string; options: [RankRule, string][] }> = {
  correctOthers: {
    label: "Whose verdicts",
    hint: "By the rank of the one who decided, within the correction window of this role.",
    options: [["HIGHER", "Lower ranks only"], ["SAME_OR_HIGHER", "The same or a lower rank"], ["ANY", "Any rank"]],
  },
  revoke: {
    label: "Whose punishments",
    hint: "By the rank of the one who issued them.",
    options: [["HIGHER", "Lower ranks only"], ["SAME_OR_HIGHER", "The same or a lower rank"]],
  },
  handTo: {
    label: "Hand to",
    hint: "Staff who take cases, by their rank.",
    options: [["SAME_OR_HIGHER", "The same or a lower rank"], ["ANY", "Any rank"]],
  },
  takeOverFrom: {
    label: "Take over from",
    hint: "Staff who have the case, by their rank.",
    options: [["HIGHER", "Lower ranks only"], ["SAME_OR_HIGHER", "The same or a lower rank"], ["ANY", "Any rank"]],
  },
  punishStaff: {
    label: "Staff it punishes",
    hint: "For every punishment of this role, by verdict or in game. Nobody punishes themselves.",
    options: [["HIGHER", "Lower ranks only"], ["SAME_OR_HIGHER", "The same or a lower rank"],
      ["NONE", "No staff at all"]],
  },
  approvedBy: {
    label: "Approval by",
    hint: "Staff who approve this role’s permanent bans, by their rank.",
    options: [["SAME_OR_HIGHER", "The same or a higher rank"], ["HIGHER", "A higher rank only"]],
  },
};

/** Every permission that punishes, by verdict or in game; "Staff it punishes" weighs them all. */
export const PUNISHING: Permission[] = ["cases.decide", "punish.kick", "punish.mute", "punish.security_ban",
  "punish.in_game"];

/** Words of the rules under a permission, so the search finds "correction" under Decide cases. */
export const RULE_WORDS: Partial<Record<Permission, string>> = {
  "cases.decide": "correction window minutes cases nobody has",
  "cases.assign": RANKS.handTo.label,
  "cases.take_over": RANKS.takeOverFrom.label,
  "cases.correct_others": RANKS.correctOthers.label,
  "punish.permanent": "second approval approval by",
  "punish.revoke": `${RANKS.revoke.label} own punishments at any time`,
  "punish.revoke_any": "own punishments at any time",
  "appeals.decide": "appeals against its own punishments",
};

/** One rule: its name and effect on the left, its control on the right. */
function RuleLine({ label, hint, children }: { label: string; hint: ReactNode; children: (id: string) => ReactNode }) {
  const id = useId();
  return (
    <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2">
      <div className="flex min-w-0 max-w-[44ch] flex-1 basis-56 flex-col">
        <label htmlFor={id} className="text-[0.875rem] font-medium">{label}</label>
        <span className="text-[0.8125rem] text-ink-3">{hint}</span>
      </div>
      {children(id)}
    </div>
  );
}

function RankChoice({ rule, props }: { rule: RankKey; props: RuleProps }) {
  const { label, hint, options } = RANKS[rule];
  return (
    <RuleLine label={label} hint={hint}>
      {(id) => (
        <select id={id} className="field w-full min-w-0 sm:w-60" value={props.draft.rules[rule]} disabled={props.locked}
          onChange={(event) => props.setRules({ ...props.draft.rules, [rule]: event.target.value as RankRule })}>
          {options.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
        </select>
      )}
    </RuleLine>
  );
}

/** A small switch for a rule, the size of the rule lines around it. */
export function RuleSwitch({ label, hint, on, disabled = false, onChange }: {
  label: string;
  hint: ReactNode;
  on: boolean;
  disabled?: boolean;
  onChange: (on: boolean) => void;
}) {
  return (
    <label className={`flex items-center justify-between gap-6 ${disabled ? "opacity-60" : "cursor-pointer"}`}>
      <span className="flex min-w-0 max-w-[52ch] flex-col">
        <span className="text-[0.875rem] font-medium">{label}</span>
        <span className="text-[0.8125rem] text-ink-3">{hint}</span>
      </span>
      <input type="checkbox" role="switch" className="peer sr-only" checked={on} disabled={disabled}
        onChange={(event) => onChange(event.target.checked)} />
      <span aria-hidden className={`switch scale-90 peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2
        peer-focus-visible:outline-[var(--focus)] ${on ? "switch-on" : ""}`}>
        <span className="switch-knob" />
      </span>
    </label>
  );
}

function Flag({ rule, label, hint, props, disabled = false }: {
  rule: FlagKey;
  label: string;
  hint: ReactNode;
  props: RuleProps;
  disabled?: boolean;
}) {
  return (
    <RuleSwitch label={label} hint={hint} on={props.draft.rules[rule]} disabled={disabled || props.locked}
      onChange={(on) => props.setRules({ ...props.draft.rules, [rule]: on })} />
  );
}

/** Minutes in which a verdict or punishment can be taken back by its giver. */
export function CorrectionWindow({ props, hint }: { props: RuleProps; hint: ReactNode }) {
  const minutes = props.draft.rules.correctionMinutes;
  return (
    <RuleLine label="Correction window" hint={hint}>
      {(id) => (
        <span className="flex items-center gap-2">
          <input id={id} type="number" min={0} max={60} className="field w-20 text-right" value={minutes}
            disabled={props.locked}
            onChange={(event) => props.setRules({ ...props.draft.rules,
              correctionMinutes: Math.max(0, Math.min(60, Math.round(Number(event.target.value) || 0))) })} />
          <span className="text-[0.875rem] text-ink-2">{minutes === 1 ? "minute" : "minutes"}</span>
        </span>
      )}
    </RuleLine>
  );
}

/** The rules under one permission, or null when it has none; a plain function, so null really means none. */
export function rulesFor(permission: Permission, props: RuleProps): ReactNode {
  const has = (key: Permission) => props.draft.permissions.has(key);
  switch (permission) {
    case "cases.decide":
      return (
        <>
          <CorrectionWindow props={props}
            hint="After a verdict, its giver can still change it; the same time holds for taking back its punishments. 0 for never." />
          <Flag rule="decideUnassigned" props={props} disabled={!has("cases.take")} label="Cases nobody has"
            hint={has("cases.take") ? "Decides such a case directly and takes it on the way."
              : "Needs Take cases, since deciding takes the case."} />
        </>
      );
    case "cases.assign":
      return <RankChoice rule="handTo" props={props} />;
    case "cases.take_over":
      return <RankChoice rule="takeOverFrom" props={props} />;
    case "cases.correct_others":
      return <RankChoice rule="correctOthers" props={props} />;
    case "punish.permanent":
      return (
        // No gap around the fold: a closed one would still leave its share of the space.
        <div className="flex flex-col">
          <RuleSwitch label="Second approval" on={props.draft.secondApproval} disabled={props.locked}
            onChange={props.setSecondApproval}
            hint="A permanent ban by this role waits until someone else approves it. Not possible in game." />
          <Unfold open={props.draft.secondApproval}>
            <div className="pt-4"><RankChoice rule="approvedBy" props={props} /></div>
          </Unfold>
        </div>
      );
    case "punish.revoke":
      return <RankChoice rule="revoke" props={props} />;
    case "appeals.decide":
      return (
        <Flag rule="answerOwnAppeals" props={props} label="Appeals against its own punishments"
          hint="Off: someone else answers appeals against punishments this role issued." />
      );
    default:
      return null;
  }
}

function OwnAnytime({ props }: { props: RuleProps }) {
  const minutes = props.draft.rules.correctionMinutes;
  return (
    <Flag rule="revokeOwnAnytime" props={props} label="Own punishments at any time"
      hint={`With a revoke permission. Off: its own punishments only within the correction window of ${minutes === 1
        ? "one minute" : `${minutes} minutes`}; others' have no time limit.`} />
  );
}

/**
 * The rules over all punishments of a role, at the top of its punishments: whom it may punish, and, for a role that
 * gives no verdicts, how long it can take a punishment back.
 */
export function PunishmentRules({ props, onShowCases }: { props: RuleProps; onShowCases: () => void }) {
  const has = (key: Permission) => props.draft.permissions.has(key);
  const minutes = props.draft.rules.correctionMinutes;
  const punishes = PUNISHING.some(has);
  const revokes = has("punish.revoke") || has("punish.revoke_any");
  // Unfolds with the first punishing or revoking permission, so switching one on below shows where its rules went;
  // its rules stay in this one place, whichever permission came first.
  return (
    <Unfold open={punishes || revokes}>
      <div className="mb-4 flex flex-col gap-3 rounded-lg border border-line bg-surface-2/50 p-4">
        <h4 className="text-[0.8125rem] font-semibold uppercase tracking-wide text-ink-3">For every punishment</h4>
        {punishes ? <RankChoice rule="punishStaff" props={props} /> : null}
        {has("cases.decide") ? (
          <p className="text-[0.8125rem] text-ink-3">
            Correction window: {minutes === 1 ? "one minute" : `${minutes} minutes`}, set under{" "}
            <button type="button" className="link" onClick={onShowCases}>Decide cases</button>.
          </p>
        ) : (
          <CorrectionWindow props={props}
            hint="After a punishment, its giver can still take it back. 0 for never." />
        )}
        {revokes ? <OwnAnytime props={props} /> : null}
      </div>
    </Unfold>
  );
}
