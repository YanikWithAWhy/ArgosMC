import {
  Ban, Bell, BookOpen, CircleStop, Clapperboard, DoorOpen, EyeOff, FolderPlus, Gavel, Hourglass, MessageSquare, MessageSquareWarning,
  MicOff, RotateCcw, Terminal, TextSelect, type LucideIcon,
} from "lucide-react";
import type { ActionType, Block, Condition, ConditionType, Reason, RuleAction, Trigger } from "../../core/contract";
import { names, plural } from "../../core/words";

// What rules are made of, in the words of the Console. The limits are the ones the Core checks.

export const TRIGGERS: { group: string; items: { value: Trigger; label: string; detail?: string }[] }[] = [
  { group: "The player writes", items: [
    { value: "chat", label: "In chat" }, { value: "private", label: "A private message" }, { value: "sign", label: "On a sign" }, { value: "book", label: "In a book" },
    { value: "command", label: "A command", detail: "the command's name" },
  ] },
  { group: "The player", items: [
    { value: "join", label: "Joins a server" }, { value: "kill", label: "Kills a player", detail: "the victim's name" }, { value: "death", label: "Dies", detail: "the killer or the cause, like lava" },
    { value: "gamemode", label: "Changes game mode", detail: "the new game mode" }, { value: "teleport", label: "Is teleported", detail: "how, like command" },
  ] },
  { group: "Someone acts on the player", items: [
    { value: "flag", label: "Anticheat flags them", detail: "the check" }, { value: "report", label: "They are reported", detail: "the category" },
    { value: "punished", label: "They are punished", detail: "the kind, like mute" }, { value: "lifted", label: "A punishment is lifted", detail: "the kind" },
  ] },
];
const ALL_TRIGGERS = TRIGGERS.flatMap(({ items }) => items);
export const triggerName = (trigger: Trigger) => ALL_TRIGGERS.find(({ value }) => value === trigger)?.label ?? trigger;
export const capital = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);
/** "In chat, on a sign" */
export function triggerNames(triggers: Trigger[]): string {
  return capital(triggers.map(triggerName).map((name) => name.charAt(0).toLowerCase() + name.slice(1)).join(", "));
}
const TEXT: ReadonlySet<Trigger> = new Set(["chat", "private", "sign", "book", "command"]);
export const hasText = (triggers: Iterable<Trigger>) => [...triggers].some((one) => TEXT.has(one));
export const aboutPunishments = (triggers: Iterable<Trigger>) => [...triggers].some((one) => one === "punished" || one === "lifted");

/**
 * Numbers of a condition: name of the field, words around it, limits and what it starts with. A `span` is a time that
 * is stored in minutes and given in whatever unit suits it.
 */
export interface Amount { key: "count" | "seconds" | "minutes" | "percent" | "hours" | "days"; before?: string; after?: string; min: number; max: number; start: number; span?: boolean }

/** The units for it, smallest first. */
export const UNITS = [
  { value: "minutes", one: "minute", minutes: 1 }, { value: "hours", one: "hour", minutes: 60 },
  { value: "days", one: "day", minutes: 1440 }, { value: "weeks", one: "week", minutes: 10_080 },
] as const;
/** The largest unit that makes a whole number of it. */
export const unitOf = (minutes: number) => UNITS.findLast((unit) => minutes > 0 && minutes % unit.minutes === 0) ?? UNITS[0];
/** "2 weeks", "1 day", "90 minutes" */
export function spanText(minutes: number): string {
  const unit = unitOf(minutes);
  return plural(minutes / unit.minutes, unit.one);
}

interface ConditionKind {
  value: ConditionType;
  label: string;
  hint?: string;
  text?: boolean;
  amounts?: Amount[];
  values?: { label: string; placeholder: string };
  line?: { label: string; placeholder: string };
  below?: [string, string];
}

/** What the servers count when an older rule does not say within what time. */
const UNSAID_MINUTES = 10;

export const CONDITIONS: { group: string; items: ConditionKind[] }[] = [
  { group: "The text", items: [
    { value: "words", label: "Has a word from the word lists", text: true },
    { value: "contains", label: "Has one of these words", text: true, hint: "Found with other letters and spaces between as well, like the word lists.", values: { label: "Words or phrases", placeholder: "One per line" } },
    { value: "links", label: "Has a link", text: true },
    { value: "caps", label: "Is written in capitals", text: true, amounts: [{ key: "percent", before: "At least", after: "% capitals", min: 50, max: 100, start: 70 }, { key: "count", before: "in", after: "letters or more", min: 1, max: 500, start: 8 }] },
    { value: "repeat", label: "Is repeated", text: true, amounts: [{ key: "count", after: "times the same text", min: 2, max: 50, start: 3 }, { key: "seconds", before: "within", after: "seconds", min: 1, max: 3600, start: 30 }] },
    { value: "flood", label: "Comes too fast", text: true, amounts: [{ key: "count", before: "More than", after: "messages", min: 1, max: 100, start: 5 }, { key: "seconds", before: "within", after: "seconds", min: 1, max: 3600, start: 5 }] },
    { value: "length", label: "Is long", text: true, amounts: [{ key: "count", before: "At least", after: "characters", min: 1, max: 10_000, start: 100 }] },
    { value: "pattern", label: "Matches a pattern", text: true, line: { label: "Regular expression", placeholder: "free\\s+(op|rank)" } },
  ] },
  { group: "How it comes about", items: [
    { value: "detail", label: "Detail is one of", hint: "What the detail is depends on what the rule waits for.", values: { label: "Details", placeholder: "One per line" } },
    { value: "count", label: "Happens repeatedly", hint: "Counts how often this rule got here for the player, on all servers together.", amounts: [{ key: "count", before: "At least", after: "times", min: 1, max: 1000, start: 3 }, { key: "minutes", before: "within", min: 1, max: 525_600, start: UNSAID_MINUTES, span: true }] },
    { value: "time", label: "Is at a certain time" },
    { value: "server", label: "Is on one of these servers", values: { label: "Servers", placeholder: "One per line" } },
    { value: "world", label: "Is in one of these worlds", values: { label: "Worlds", placeholder: "One per line" } },
    { value: "gamemode", label: "Player is in one of these game modes", values: { label: "Game modes", placeholder: "creative" } },
  ] },
  { group: "The player", items: [
    { value: "playtime", label: "Playtime", below: ["At least", "Less than"], amounts: [{ key: "hours", after: "hours played", min: 0, max: 100_000, start: 1 }] },
    { value: "first_seen", label: "First joined", below: ["At least", "Less than"], amounts: [{ key: "hours", after: "hours ago", min: 0, max: 100_000, start: 24 }] },
    { value: "punishments", label: "Was punished before", amounts: [{ key: "count", before: "At least", after: "times", min: 1, max: 1000, start: 1 }, { key: "days", before: "within", after: "days", min: 1, max: 365, start: 365 }] },
    { value: "reports", label: "Has open cases", amounts: [{ key: "count", before: "At least", after: "open cases", min: 1, max: 100, start: 1 }] },
    { value: "banned_alt", label: "Shares a connection with banned accounts", amounts: [{ key: "count", before: "At least", after: "banned accounts", min: 1, max: 10, start: 1 }] },
    { value: "staff", label: "Is on the team" },
    { value: "permission", label: "Has a permission", line: { label: "Permission", placeholder: "argos.panoptes.links" } },
  ] },
  { group: "Several conditions", items: [
    { value: "all", label: "All of these" },
    { value: "any", label: "At least one of these" },
  ] },
];
const KINDS = new Map(CONDITIONS.flatMap(({ items }) => items).map((kind) => [kind.value, kind]));
export const kindOf = (type: ConditionType): ConditionKind => KINDS.get(type) ?? { value: type, label: type };

export const DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"].map((value) => ({ value, label: value.charAt(0) + value.slice(1).toLowerCase() }));

interface ActionKind {
  value: ActionType;
  label: string;
  hint?: string;
  icon: LucideIcon;
  /** Only when there is a text that can be stopped. */
  text?: boolean;
  punishes?: boolean;
  line?: { label: string; placeholder?: string; needed?: boolean };
  amounts?: (Amount & { key: "seconds" | "minutes" })[];
}

export const ACTIONS: { group: string; items: ActionKind[] }[] = [
  { group: "The text", items: [
    { value: "block", label: "Block it", hint: "Nobody sees it, the player is told why.", icon: Ban, text: true },
    { value: "censor", label: "Star out the words", icon: TextSelect, text: true },
    { value: "shadow", label: "Hide it from others", hint: "Only the player sees it, as if it was sent.", icon: EyeOff, text: true },
    { value: "warn", label: "Let through with a reminder", icon: MessageSquareWarning, text: true, line: { label: "Reminder", placeholder: "The usual reminder of the rules" } },
    { value: "slow", label: "Slow the player down", icon: Hourglass, amounts: [{ key: "seconds", before: "One message every", after: "seconds", min: 1, max: 600, start: 5 }, { key: "minutes", before: "for", min: 1, max: 1440, start: 5, span: true }] },
  ] },
  { group: "The team", items: [
    { value: "notify", label: "Tell staff in game", icon: Bell, line: { label: "What to tell them", placeholder: "The rule and the text" } },
    { value: "open_case", label: "Open a case", icon: FolderPlus },
    { value: "record", label: "Save a black box recording", hint: "The minute before, to watch later.", icon: Clapperboard },
  ] },
  { group: "The player", items: [
    { value: "message", label: "Tell the player", icon: MessageSquare, line: { label: "Message", needed: true } },
    { value: "kick", label: "Kick", icon: DoorOpen, punishes: true, line: { label: "Reason the player sees", placeholder: "The name of the rule" } },
    { value: "mute", label: "Mute for a moment", icon: MicOff, punishes: true, amounts: [{ key: "minutes", after: "minutes", min: 1, max: 60, start: 10 }], line: { label: "Reason the player sees", placeholder: "The name of the rule" } },
    { value: "punish", label: "Punish by the catalogue", hint: "With a case that is closed at once.", icon: Gavel, punishes: true },
  ] },
  { group: "The rule", items: [
    { value: "reset_count", label: "Start the count over", icon: RotateCcw },
    { value: "stop", label: "Skip all rules below", icon: CircleStop },
    { value: "command", label: "Run a console command", hint: "%player%, %uuid%, %server% and %rule% are filled in.", icon: Terminal, line: { label: "Command, without the slash", needed: true } },
  ] },
];
const DEEDS = new Map(ACTIONS.flatMap(({ items }) => items).map((kind) => [kind.value, kind]));
export const deedOf = (type: ActionType): ActionKind => DEEDS.get(type) ?? { value: type, label: type, icon: BookOpen };

// The tree while it is edited: like the stored one, but every part has a key, so React and the motion keep track.

export interface Check extends Omit<Condition, "of"> { key: number; of: Check[] }
export type Step =
  | { key: number; kind: "if"; check: Check; then: Step[]; else: Step[] }
  | { key: number; kind: "do"; action: RuleAction };

let last = 0;
const fresh = () => ++last;

export function newCheck(type: ConditionType): Check {
  const kind = kindOf(type);
  const check: Check = { key: fresh(), type, of: type === "all" || type === "any" ? [newCheck("staff")] : [] };
  for (const { key, start } of kind.amounts ?? []) {
    check[key] = start;
  }
  if (type === "time") {
    check.from = "22:00";
    check.to = "06:00";
  }
  return check;
}
export function newAction(type: ActionType): RuleAction {
  const action: RuleAction = { type };
  for (const { key, start } of deedOf(type).amounts ?? []) {
    action[key] = start;
  }
  return action;
}
export const newIf = (type: ConditionType): Step => ({ key: fresh(), kind: "if", check: newCheck(type), then: [], else: [] });
export const newDo = (type: ActionType): Step => ({ key: fresh(), kind: "do", action: newAction(type) });

const checkFrom = ({ of, ...rest }: Condition): Check => ({
  ...rest, ...(rest.type === "count" ? { minutes: rest.minutes ?? UNSAID_MINUTES } : {}), key: fresh(), of: (of ?? []).map(checkFrom),
});
export const stepsFrom = (blocks: Block[] | undefined): Step[] => (blocks ?? []).map((block) => block.do
  ? { key: fresh(), kind: "do", action: block.do }
  : { key: fresh(), kind: "if", check: checkFrom(block.if!), then: stepsFrom(block.then), else: stepsFrom(block.else) });

export function copyStep(step: Step): Step {
  const again = (check: Check): Check => ({ ...check, key: fresh(), of: check.of.map(again) });
  return step.kind === "do" ? { ...step, key: fresh(), action: { ...step.action } }
    : { ...step, key: fresh(), check: again(step.check), then: step.then.map(copyStep), else: step.else.map(copyStep) };
}

const checkTo = ({ key: _, of, ...rest }: Check): Condition => ({ ...rest, ...(of.length ? { of: of.map(checkTo) } : {}) });
export const blocksOf = (steps: Step[]): Block[] => steps.map((step) => step.kind === "do"
  ? { do: step.action }
  : { if: checkTo(step.check), then: blocksOf(step.then), else: blocksOf(step.else) });

function wrongAmount({ min, max, span }: Amount, value: number | undefined): string | null {
  if (value !== undefined && value >= min && value <= max) {
    return null;
  }
  if (span) {
    return value !== undefined && value > max ? `Choose at most ${spanText(max)}.` : "Say how long.";
  }
  return `Choose ${min.toLocaleString("en")} to ${max.toLocaleString("en")}.`;
}

/** What is wrong with one condition or action, in a few words, or null. */
export function wrongCheck(check: Check, triggers: ReadonlySet<Trigger>): string | null {
  const kind = kindOf(check.type);
  if (kind.text && !hasText(triggers)) {
    return "This needs a text, so the rule has to wait for something the player writes.";
  }
  for (const amount of kind.amounts ?? []) {
    const wrong = wrongAmount(amount, check[amount.key]);
    if (wrong) {
      return wrong;
    }
  }
  if (kind.values && !check.values?.some((value) => value.trim())) {
    return "Enter at least one.";
  }
  if (kind.line && !check.text?.trim()) {
    return "This is missing.";
  }
  // Whether a pattern is valid is for the Core to say: it reads them as Java does, not as a browser would.
  return check.type === "time" && !(check.from && check.to) ? "Choose both times." : null;
}
export function wrongAction(action: RuleAction, triggers: ReadonlySet<Trigger>): string | null {
  const kind = deedOf(action.type);
  if (kind.text && !hasText(triggers)) {
    return "There is no text to act on. Let the rule wait for something the player writes.";
  }
  if (kind.punishes && aboutPunishments(triggers)) {
    return "A rule about punishments cannot punish, or it would set itself off again.";
  }
  for (const amount of kind.amounts ?? []) {
    const wrong = wrongAmount(amount, action[amount.key]);
    if (wrong) {
      return wrong;
    }
  }
  if (kind.line?.needed && !action.text?.trim()) {
    return "This is missing.";
  }
  return action.type === "punish" && !action.reasonId ? "Choose a reason." : null;
}
const wrongIn = (check: Check, triggers: ReadonlySet<Trigger>): boolean => wrongCheck(check, triggers) !== null || check.of.some((one) => wrongIn(one, triggers))
  || ((check.type === "all" || check.type === "any") && check.of.length === 0);
export const wrongSteps = (steps: Step[], triggers: ReadonlySet<Trigger>): boolean => steps.some((step) => step.kind === "do"
  ? wrongAction(step.action, triggers) !== null
  : wrongIn(step.check, triggers) || wrongSteps(step.then, triggers) || wrongSteps(step.else, triggers));
export const actionsIn = (steps: Step[]): number => steps.reduce((sum, step) => sum + (step.kind === "do" ? 1 : actionsIn(step.then) + actionsIn(step.else)), 0);

// A rule in words --------------------------------------------------------------------------------------------------

/** A condition as the rest of a sentence that starts with "If". */
export function checkText({ type, of = [], values = [], not, text, count, seconds, minutes, percent, hours, days, below, from, to, sameDetail }: Condition, within = false): string {
  const is = not ? "is not" : "is";
  const has = not ? "does not have" : "has";
  const listed = names(values, 4, "or");
  switch (type) {
    case "all":
    case "any": {
      const parts = of.map((one) => checkText(one, true)).join(type === "all" ? " and " : " or ");
      return not ? `not (${parts})` : within && of.length > 1 ? `(${parts})` : parts;
    }
    case "words": return `the text ${has} a listed word`;
    case "contains": return `the text ${has} ${listed}`;
    case "links": return `the text ${has} a link`;
    case "pattern": return `the text ${not ? "does not match" : "matches"} ${text ?? "a pattern"}`;
    case "caps": return `the text ${is} ${percent ?? 70}% capitals or more`;
    case "repeat": return `the same text ${not ? "does not come" : "comes"} ${plural(count ?? 3, "time")} within ${plural(seconds ?? 30, "second")}`;
    case "flood": return `${not ? "no more" : "more"} than ${plural(count ?? 5, "message")} come within ${plural(seconds ?? 5, "second")}`;
    case "length": return `the text ${has} ${plural(count ?? 100, "character")} or more`;
    case "detail": return `the detail ${is} ${listed}`;
    case "count": return `it ${not ? "did not happen" : "happened"} ${plural(count ?? 1, "time")} within ${spanText(minutes ?? UNSAID_MINUTES)}${sameDetail ? " with the same detail" : ""}`;
    case "time": return `it ${is} between ${from} and ${to}${values.length ? ` on ${names(values.map((day) => day.charAt(0) + day.slice(1).toLowerCase()), 7, "or")}` : ""}`;
    case "server": return `the server ${is} ${listed}`;
    case "world": return `the world ${is} ${listed}`;
    case "gamemode": return `the game mode ${is} ${listed}`;
    case "playtime": return `the player ${not ? "did not play" : "played"} ${below ? "less than" : "at least"} ${plural(hours ?? 1, "hour")}`;
    case "first_seen": return `the player ${not ? "did not first join" : "first joined"} ${below ? "less than" : "at least"} ${plural(hours ?? 1, "hour")} ago`;
    case "punishments": return `the player ${not ? "was not" : "was"} punished ${plural(count ?? 1, "time")} within ${plural(days ?? 365, "day")}`;
    case "reports": return `the player ${has} ${plural(count ?? 1, "open case")}`;
    case "banned_alt": return `the player ${not ? "does not share" : "shares"} a connection with ${plural(count ?? 1, "banned account")}`;
    case "staff": return `the player ${is} on the team`;
    case "permission": return `the player ${has} the permission ${text ?? ""}`;
  }
}
export function actionText(action: RuleAction, reasons?: Reason[]): string {
  const kind = deedOf(action.type);
  switch (action.type) {
    case "punish": return `punish for ${reasons?.find(({ id }) => id === action.reasonId)?.name ?? "a reason of the catalogue"}`;
    case "mute": return `mute for ${plural(action.minutes ?? 10, "minute")}`;
    case "slow": return `slow down to one message every ${plural(action.seconds ?? 5, "second")} for ${spanText(action.minutes ?? 5)}`;
    default: return kind.label.charAt(0).toLowerCase() + kind.label.slice(1);
  }
}

/** How many conditions and actions a rule has, however deep. */
export const stepsIn = (blocks: Block[] = []): number => blocks.reduce((sum, block) => sum + 1 + stepsIn(block.then) + stepsIn(block.else), 0);

/** Only the first `most` steps of a rule, in the order they are read. The number is what is left of them. */
export function firstSteps(blocks: Block[] = [], most: number): [Block[], number] {
  const kept: Block[] = [];
  let left = most;
  for (const block of blocks) {
    if (left === 0) {
      break;
    }
    const [then, after] = firstSteps(block.then, left - 1);
    const [otherwise, rest] = firstSteps(block.else, after);
    kept.push(block.do ? block : { if: block.if, then, else: otherwise });
    left = rest;
  }
  return [kept, left];
}
