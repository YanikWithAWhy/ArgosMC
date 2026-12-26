import type {
  CaseOrigin, CaseRow, CaseStatus, CheckVerdict, Level, Permission, Person, PlannedPunishment, Priority, PunishmentRow,
  PunishmentType, RankRule, ReasonKind, Resolution,
} from "./contract";
import { isoSeconds, moment, punishmentLength } from "./time";

// How the Console names things. One name per thing, everywhere the same.

export const PRIORITY: Record<Priority, { label: string; tone: "critical" | "high" | "medium" | "low"; bars: number }> = {
  P1: { label: "Critical", tone: "critical", bars: 4 },
  P2: { label: "High", tone: "high", bars: 3 },
  P3: { label: "Medium", tone: "medium", bars: 2 },
  P4: { label: "Low", tone: "low", bars: 1 },
};
export const PRIORITIES: Priority[] = ["P1", "P2", "P3", "P4"];

export const CASE_STATUS: Record<CaseStatus, string> = {
  NEW: "New",
  IN_PROGRESS: "In progress",
  WAITING: "On hold",
  APPROVAL: "Needs approval",
  CLOSED: "Closed",
};

/** One short phrase for where a case stands, the most telling part first. */
export function caseState(row: CaseRow): string {
  if (row.status === "CLOSED") {
    return row.resolution ? RESOLUTION[row.resolution].closed : "Closed";
  }
  return row.awaitingApproval ? "Needs approval" : row.awaitingWave ? "Waits for ban wave" : CASE_STATUS[row.status];
}

export const ORIGIN: Record<CaseOrigin, string> = {
  REPORT: "Report",
  FLAGS: "Anticheat",
  SECURITY_BAN: "Security ban",
  STAFF: "Staff",
  PANOPTES: "Panoptes",
};

export const RESOLUTION: Record<Resolution, { label: string; closed: string; hint: string; tone: "critical" | "good" | "plain" }> = {
  JUSTIFIED: { label: "Justified", closed: "Justified", hint: "The player broke a rule and is punished.", tone: "critical" },
  UNJUSTIFIED: { label: "Unjustified", closed: "Unjustified", hint: "The player did nothing wrong.", tone: "good" },
  UNCLEAR: { label: "Unclear", closed: "Unclear", hint: "There is not enough to decide on.", tone: "plain" },
};

export const PUNISHMENT: Record<PunishmentType, string> = {
  WARN: "Warning",
  KICK: "Kick",
  MUTE: "Mute",
  BAN: "Ban",
  IP_BAN: "IP ban",
  SECURITY_BAN: "Security ban",
};

export const punishmentName = (type: string) => PUNISHMENT[type as PunishmentType] ?? sentence(type);

/** The same within a sentence: "mute", "security ban", but "IP ban". */
export const punishmentWord = (type: string) => (type === "IP_BAN" ? PUNISHMENT.IP_BAN : punishmentName(type).toLowerCase());

export const PUNISHMENT_SOURCE: Record<PunishmentRow["source"], string> = {
  CONSOLE: "Console",
  INGAME: "In game",
  EMERGENCY: "Emergency mode",
  PANOPTES: "Panoptes",
};

const KIND: Record<ReasonKind, string> = { WARN: "Warning", MUTE: "Mute", BAN: "Ban" };

/** "Ban, 30 days" or just "Warning". */
export const planned = ({ kind, seconds }: PlannedPunishment) =>
  kind === "WARN" ? KIND.WARN : `${KIND[kind]}, ${punishmentLength(seconds)}`;

export function levelText({ kind, duration }: Level): string {
  if (kind === "WARN" || duration === null) {
    return KIND[kind];
  }
  return `${KIND[kind]}, ${duration === "permanent" ? duration : punishmentLength(isoSeconds(duration) ?? 0)}`;
}

export const CHECK_VERDICT: Record<CheckVerdict, { label: string; tone: "plain" | "good" | "high" | "medium"; hint: string }> = {
  COLLECTING: { label: "Collecting", tone: "plain", hint: "Too few decided cases to judge this check yet." },
  READY: { label: "Ready to punish", tone: "medium", hint: "This silent check is right often enough to act on its own." },
  GOOD: { label: "Reliable", tone: "good", hint: "Few of the players it flagged were found innocent." },
  TOO_MANY_FALSE_ALARMS: { label: "Too many false alarms", tone: "high", hint: "Switch it to silent or loosen it in checks.yml." },
};

/** What the parts of a score are called; the detail beside it comes from the Core. */
export const FACTOR: Record<string, string> = {
  flags: "Anticheat flags",
  new_account: "New account",
  reports: "Reports",
  prior_punishments: "Earlier punishments",
  banned_alt: "Linked account is banned",
  vpn: "VPN or hosting address",
  clean_history: "Long clean history",
  security_ban: "Security ban in force",
  online_flagged: "Online and flagged now",
  aging: "Waiting for a while",
};

/** What a permission is called; what exactly it allows comes from the Core. Alerts stand under "Alerts in game". */
export const PERMISSION: Record<Permission, string> = {
  "cases.view": "See cases",
  "cases.take": "Take cases",
  "cases.hold": "Put cases on hold",
  "cases.decide": "Decide cases",
  "cases.assign": "Hand cases to others",
  "cases.take_over": "Take over cases",
  "cases.correct_others": "Change verdicts of others",
  "cases.decide_security_ban": "Decide security bans",
  "score.breakdown": "See what is behind a score",
  "panoptes.view": "See Panoptes rules",
  "notes.write": "Write notes",
  "evidence.add": "Add evidence",
  "evidence.remove_any": "Remove evidence of others",
  "players.connections": "See connections",
  "players.links": "See linked accounts",
  "players.goto": "Go to players in game",
  "players.moment": "Look around a moment",
  "blackbox.watch": "Watch black box recordings",
  "punish.kick": "Kick players",
  "punish.mute": "Mute players",
  "punish.security_ban": "Issue security bans",
  "punish.in_game": "Punish in emergency mode",
  "punish.permanent": "Ban permanently",
  "punish.ip": "Ban by IP",
  "punish.revoke": "Revoke punishments",
  "punish.revoke_any": "Revoke any punishment",
  "waves.skip": "Skip the ban wave",
  "appeals.decide": "Answer appeals",
  "alerts.reports": "New reports",
  "alerts.punishments": "Punishments",
  "alerts.flags": "Anticheat cases",
  "alerts.panoptes": "Panoptes",
  "catalog.edit": "Change the catalogue",
  "emergency.switch": "Switch emergency mode",
  "waves.manage": "Manage ban waves",
  "audit.view": "Read the audit log",
  "servers.manage": "Manage servers",
  "status.view": "See the status",
  "panoptes.manage": "Change Panoptes rules",
  "notifications.manage": "Set up Discord",
  "panoptes.commands": "Let Panoptes run commands",
  "staff.manage": "Manage team and roles",
};

export const RANK_RULE: Record<RankRule, string> = {
  HIGHER: "Only higher roles",
  SAME_OR_HIGHER: "The same or higher roles",
  ANY: "Any role",
  NONE: "Nobody",
};

/** "case_verdict" becomes "Case verdict": for names the Console has no better words for. */
export function sentence(key: string): string {
  const text = key.replace(/([a-z])([A-Z])/g, "$1 $2").replace(/[_-]+/g, " ").trim().toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

export const plural = (count: number, one: string, many = `${one}s`) => `${count.toLocaleString("en")} ${count === 1 ? one : many}`;

/** "Ana, Ben and 3 more", or with `word` "Ana, Ben or 3 more". */
export function names(list: string[], most = 3, word = "and"): string {
  if (list.length <= most) {
    return list.length < 2 ? list.join("") : `${list.slice(0, -1).join(", ")} ${word} ${list.at(-1)}`;
  }
  return `${list.slice(0, most - 1).join(", ")} ${word} ${list.length - most + 1} more`;
}

const PLATFORM: Record<string, string> = { JAVA: "Java", BEDROCK: "Bedrock" };
export const platformName = (platform: string) => PLATFORM[platform.toUpperCase()] ?? sentence(platform);

/** The key that goes with shortcuts on this computer. */
export const CTRL = /mac|iphone|ipad/i.test(navigator.userAgent) ? "⌘" : "Ctrl";

/** Clients say what they are in one small word, some with their version: "vanilla", "fabric", "lunarclient:v2.16". */
export const clientName = (brand: string) => (brand.toLowerCase() === "neoforge" ? "NeoForge" : brand.charAt(0).toUpperCase() + brand.slice(1));

export const serverRole = (role: "AGENT" | "GATEWAY") => (role === "GATEWAY" ? "Proxy (Gateway)" : "Server (Agent)");

/** Details the Core stores as free JSON: only what is a plain text or number is worth showing. */
export function text(value: unknown): string | null {
  if (typeof value === "string") {
    return value || null;
  }
  return typeof value === "number" || typeof value === "boolean" ? String(value) : null;
}

export const list = (value: unknown): string[] => (Array.isArray(value) ? value.map(text).filter((one) => one !== null) : []);

/** Someone the Core names in an event, if it does. */
export function personIn(value: unknown): Person | null {
  const person = value as Partial<Person> | null | undefined;
  return person?.id && person.name ? { id: person.id, name: person.name } : null;
}

/** Any value of an audit entry or event, readable. */
export function shown(value: unknown): string {
  if (value === null || value === undefined) {
    return "none";
  }
  if (typeof value === "string" && /^\d{4}-\d\d-\d\dT\d\d:\d\d/.test(value) && !Number.isNaN(Date.parse(value))) {
    return moment(value);
  }
  if (Array.isArray(value)) {
    return value.length ? value.map(shown).join(", ") : "none";
  }
  if (typeof value === "object") {
    return Object.entries(value).map(([key, inner]) => `${sentence(key)}: ${shown(inner)}`).join("; ");
  }
  return typeof value === "boolean" ? (value ? "yes" : "no") : String(value);
}
