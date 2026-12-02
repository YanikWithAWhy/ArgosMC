import type {
  PanoptesAction, PanoptesActionType, PanoptesBlock, PanoptesCondition, PanoptesConditionType, PanoptesTrigger,
} from "../../../api/types";

/** What a rule can wait for, in the order the editor offers them. */
export const TRIGGERS: { value: PanoptesTrigger; label: string; hint: string }[] = [
  { value: "chat", label: "Chat message", hint: "Before anyone sees it" },
  { value: "private", label: "Private message", hint: "By the message commands, such as /msg" },
  { value: "sign", label: "Sign", hint: "On setting the text" },
  { value: "book", label: "Book", hint: "On writing or signing" },
  { value: "command", label: "Other command", hint: "The command line, before it runs" },
  { value: "join", label: "Joining a server", hint: "After the Core has sent the player’s data" },
  { value: "flag", label: "Anticheat flag", hint: "At most once a minute per check" },
  { value: "report", label: "Reported", hint: "Someone reported the player" },
  { value: "kill", label: "Killing a player", hint: "The player killed another player" },
  { value: "death", label: "Dying", hint: "The player died" },
  { value: "gamemode", label: "Game mode change", hint: "The player's game mode changed" },
  { value: "teleport", label: "Teleport", hint: "By a command, a plugin or a portal" },
  { value: "punished", label: "Punished", hint: "The player got a punishment" },
  { value: "lifted", label: "Punishment lifted", hint: "A ban or mute of the player was taken back" },
];

/** What the detail condition compares for each trigger that has one. */
export const DETAIL_OF: Partial<Record<PanoptesTrigger, string>> = {
  command: "the command's name",
  flag: "the check, such as Fly",
  report: "the category, such as hacking",
  kill: "the victim's name",
  death: "the killer's name, or the cause such as lava",
  gamemode: "the new game mode, such as creative",
  teleport: "how: command, plugin or a portal",
  punished: "the kind, such as mute or ban",
  lifted: "the kind, ban or mute",
};

/** Rules on these may not punish, kick or mute, or they would set themselves off again. */
export const PUNISHMENT_TRIGGERS: PanoptesTrigger[] = ["punished", "lifted"];
export const PUNISHING_ACTIONS: PanoptesActionType[] = ["punish", "kick", "mute"];

export const TEXT_TRIGGERS: PanoptesTrigger[] = ["chat", "private", "sign", "book", "command"];

export const TRIGGER_NAMES: Record<PanoptesTrigger, string> = Object.fromEntries(
  TRIGGERS.map((trigger) => [trigger.value, trigger.label])) as Record<PanoptesTrigger, string>;

type ConditionGroup = "Text" | "Count and time" | "Player" | "Place and event";

/** The conditions a block can check, grouped as the editor lists them. */
export const CONDITIONS: { value: Exclude<PanoptesConditionType, "all" | "any">; label: string; group: ConditionGroup;
  text?: boolean }[] = [
  { value: "words", label: "Has a word of the lists", group: "Text", text: true },
  { value: "contains", label: "Has one of these words", group: "Text", text: true },
  { value: "links", label: "Has a link", group: "Text", text: true },
  { value: "pattern", label: "Matches a pattern", group: "Text", text: true },
  { value: "caps", label: "Mostly capitals", group: "Text", text: true },
  { value: "repeat", label: "Same text again", group: "Text", text: true },
  { value: "flood", label: "Writing too fast", group: "Text", text: true },
  { value: "length", label: "Long text", group: "Text", text: true },
  { value: "count", label: "Times this rule got here", group: "Count and time" },
  { value: "time", label: "Time of day", group: "Count and time" },
  { value: "playtime", label: "Time played", group: "Player" },
  { value: "first_seen", label: "First joined", group: "Player" },
  { value: "punishments", label: "Earlier punishments", group: "Player" },
  { value: "reports", label: "Open cases", group: "Player" },
  { value: "banned_alt", label: "Linked to a banned account", group: "Player" },
  { value: "staff", label: "Is staff", group: "Player" },
  { value: "permission", label: "Has a permission", group: "Player" },
  { value: "server", label: "Server", group: "Place and event" },
  { value: "world", label: "World", group: "Place and event" },
  { value: "gamemode", label: "Game mode", group: "Place and event" },
  { value: "detail", label: "Detail: check, victim, command…", group: "Place and event" },
];

export const TEXT_CONDITIONS = new Set(CONDITIONS.filter((condition) => condition.text).map((condition) => condition.value));

/** In order of what they do to the text, then the rest. */
export const ACTIONS: { value: PanoptesActionType; label: string; hint: string }[] = [
  { value: "warn", label: "Let it through, remind the player", hint: "Sent, with a reminder of the rules" },
  { value: "censor", label: "Censor it", hint: "Listed words and matches become stars" },
  { value: "block", label: "Block it, tell the player", hint: "Nobody sees it; the player gets the reason" },
  { value: "shadow", label: "Shadow block", hint: "Only the player sees it, as if it was sent" },
  { value: "message", label: "Message the player", hint: "A text of your own" },
  { value: "slow", label: "Slow the player down", hint: "They may only write every few seconds for a while" },
  { value: "notify", label: "Tell staff online", hint: "Staff with Panoptes alerts see it in chat" },
  { value: "open_case", label: "Open a case", hint: "For staff to review. Uses the player’s open case if there is one." },
  { value: "punish", label: "Punish", hint: "For a catalogue reason, with a case that is closed at once" },
  { value: "kick", label: "Kick", hint: "Off the network; they can join again. Never staff." },
  { value: "mute", label: "Mute", hint: "For up to an hour, like a quick mute. Never staff." },
  { value: "record", label: "Save a recording", hint: "The minute before, as with a flag; needs the blackbox" },
  { value: "command", label: "Run a command", hint: "Runs as the server console. Needs its own permission." },
  { value: "reset_count", label: "Start the count over", hint: "The next time counts as the first again" },
  { value: "stop", label: "Stop", hint: "No further rule runs for this" },
];

export const ACTION_NAMES = Object.fromEntries(ACTIONS.map((action) => [action.value, action.label])) as
  Record<PanoptesActionType, string>;

/** What an action did, in a few words, for the list of what Panoptes did. */
export const ACTION_DONE: Record<PanoptesActionType, string> = {
  warn: "reminded",
  censor: "censored",
  block: "blocked",
  shadow: "shadow blocked",
  message: "messaged",
  slow: "slowed down",
  notify: "told staff",
  open_case: "opened a case",
  punish: "punished",
  kick: "kicked",
  mute: "muted",
  record: "saved a recording",
  command: "ran a command",
  reset_count: "count started over",
  stop: "stopped further rules",
};

export const DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"];

/** The units a count's time span is given in, largest first; a span is kept in minutes. */
export const SPAN_UNITS = [
  { minutes: 10080, one: "week", many: "weeks" },
  { minutes: 1440, one: "day", many: "days" },
  { minutes: 60, one: "hour", many: "hours" },
  { minutes: 1, one: "minute", many: "minutes" },
] as const;

/** The longest span a count may look back on: a year. */
export const MAX_SPAN_MINUTES = 525_600;

/** The largest unit the span is a whole number of. */
export function spanUnit(minutes: number) {
  return SPAN_UNITS.find((unit) => minutes > 0 && minutes % unit.minutes === 0) ?? SPAN_UNITS[3];
}

/** A span in words, such as "2 weeks" or "90 minutes". */
export function describeSpan(minutes: number): string {
  const unit = spanUnit(minutes);
  const count = minutes / unit.minutes;
  return `${count} ${count === 1 ? unit.one : unit.many}`;
}
export const GAME_MODES = ["survival", "creative", "adventure", "spectator"];

export function newCondition(type: PanoptesCondition["type"]): PanoptesCondition {
  switch (type) {
    case "all":
    case "any":
      return { type, of: [{ type: "words" }] };
    case "contains":
    case "server":
    case "world":
    case "detail":
      return { type, values: [] };
    case "gamemode":
      return { type, values: ["survival"] };
    case "pattern":
      return { type, text: "" };
    case "caps":
      return { type, percent: 70, count: 8 };
    case "repeat":
      return { type, count: 3, seconds: 30 };
    case "flood":
      return { type, count: 5, seconds: 5 };
    case "length":
      return { type, count: 100 };
    case "count":
      return { type, count: 3, minutes: 10 };
    case "time":
      return { type, from: "22:00", to: "06:00", values: [] };
    case "playtime":
      return { type, hours: 2, below: true };
    case "first_seen":
      return { type, hours: 24, below: true };
    case "punishments":
      return { type, count: 1, days: 30 };
    case "reports":
    case "banned_alt":
      return { type, count: 1 };
    case "permission":
      return { type, text: "" };
    default:
      return { type };
  }
}

export function newAction(type: PanoptesActionType): PanoptesAction {
  switch (type) {
    case "slow":
      return { type, seconds: 5, minutes: 5 };
    case "mute":
      return { type, minutes: 10 };
    case "punish":
      return { type, reasonId: null };
    case "message":
    case "command":
      return { type, text: "" };
    default:
      return { type };
  }
}

const plural = (count: number | undefined, one: string, many = `${one}s`) => `${count ?? 0} ${count === 1 ? one : many}`;
const list = (values: string[] | undefined) => (values ?? []).filter(Boolean).join(", ") || "…";

/** A condition in words, as the rule list shows it. */
export function describeCondition(condition: PanoptesCondition): string {
  const words = ((): string => {
    switch (condition.type) {
      case "all":
      case "any":
        return (condition.of ?? []).map(describeCondition).join(condition.type === "all" ? " and " : " or ");
      case "words":
        return "the text has a word of the lists";
      case "contains":
        return `the text has ${list(condition.values)}`;
      case "links":
        return "the text has a link";
      case "pattern":
        return `the text matches ${condition.text || "…"}`;
      case "caps":
        return `${condition.percent ?? 70} % capitals or more`;
      case "repeat":
        return `the same text ${plural(condition.count, "time")} within ${condition.seconds ?? 30} s`;
      case "flood":
        return `more than ${plural(condition.count, "text")} within ${condition.seconds ?? 5} s`;
      case "length":
        return `${condition.count ?? 100} characters or more`;
      case "count":
        return `this rule got here at least ${plural(condition.count, "time")}`
          + `${condition.sameDetail ? " for the same detail" : ""} within ${describeSpan(condition.minutes ?? 10)}`;
      case "staff":
        return "is staff";
      case "time":
        return `between ${condition.from || "00:00"} and ${condition.to || "24:00"}${condition.values?.length
          ? ` on ${condition.values.map((day) => day.slice(0, 1) + day.slice(1).toLowerCase()).join(", ")}` : ""}`;
      case "playtime":
        return `played ${condition.below ? "less than" : "at least"} ${plural(condition.hours, "hour")}`;
      case "first_seen":
        return `first joined ${condition.below ? "less than" : "at least"} ${plural(condition.hours, "hour")} ago`;
      case "punishments":
        return `${plural(condition.count, "punishment")} or more in ${plural(condition.days, "day")}`;
      case "reports":
        return `${plural(condition.count, "open case")} or more`;
      case "banned_alt":
        return `linked to ${plural(condition.count ?? 1, "banned account")} or more`;
      case "permission":
        return `has ${condition.text || "…"}`;
      case "server":
        return `on ${list(condition.values)}`;
      case "world":
        return `in ${list(condition.values)}`;
      case "gamemode":
        return `in ${list(condition.values)} mode`;
      case "detail":
        return `it is ${list(condition.values)}`;
    }
  })();
  if (!condition.not) {
    return words;
  }
  return condition.type === "all" || condition.type === "any" ? `not (${words})` : `not: ${words}`;
}

export function describeAction(action: PanoptesAction, reasonName: (id: number | null | undefined) => string): string {
  switch (action.type) {
    case "punish":
      return `punish for ${reasonName(action.reasonId)}`;
    case "slow":
      return `slow down to every ${action.seconds ?? 5} s for ${action.minutes ?? 5} min`;
    case "mute":
      return `mute for ${action.minutes ?? 10} min${action.text ? `: “${action.text}”` : ""}`;
    case "kick":
      return action.text ? `kick: “${action.text}”` : "kick";
    case "message":
      return `message: “${action.text ?? ""}”`;
    case "command":
      return `run /${(action.text ?? "").replace(/^\//, "")}`;
    default:
      return ACTION_NAMES[action.type].toLowerCase();
  }
}

/** Whether a block, or one inside it, needs a permission the user may not have. */
export function usesCommand(blocks: PanoptesBlock[]): boolean {
  return blocks.some((block) => block.do?.type === "command" || usesCommand(block.then ?? [])
    || usesCommand(block.else ?? []));
}

/** The query of the Panoptes page, which the editor updates too. */
export const PANOPTES_KEY = ["panoptes"] as const;
