import type { CaseOrigin, CaseStatus, PunishmentType, Resolution } from "../api/types";

// The Console is in English; British English gives day-month order and a 24-hour clock. Times are local.
const LOCALE = "en-GB";
const dateTime = new Intl.DateTimeFormat(LOCALE, { dateStyle: "medium", timeStyle: "short" });
const date = new Intl.DateTimeFormat(LOCALE, { dateStyle: "medium" });
const time = new Intl.DateTimeFormat(LOCALE, { timeStyle: "short" });
const withSeconds = new Intl.DateTimeFormat(LOCALE, { timeStyle: "medium" });
const relative = new Intl.RelativeTimeFormat(LOCALE, { numeric: "auto", style: "long" });

export const formatDateTime = (iso: string) => dateTime.format(new Date(iso));
export const formatDate = (iso: string) => date.format(new Date(iso));
export const formatTime = (iso: string) => time.format(new Date(iso));
/** With seconds, where the order of a few lines in one minute matters. */
export const formatSeconds = (iso: string) => withSeconds.format(new Date(iso));

const UNITS: [Intl.RelativeTimeFormatUnit, number][] = [
  ["year", 365 * 24 * 3600],
  ["month", 30 * 24 * 3600],
  ["week", 7 * 24 * 3600],
  ["day", 24 * 3600],
  ["hour", 3600],
  ["minute", 60],
];

/** "3 hr. ago", "in 2 days" */
export function formatRelative(iso: string, now = Date.now()): string {
  const seconds = (new Date(iso).getTime() - now) / 1000;
  for (const [unit, size] of UNITS) {
    if (Math.abs(seconds) >= size) {
      return relative.format(Math.round(seconds / size), unit);
    }
  }
  return "just now";
}

/** 5400 → "1 h 30 min" */
export function formatDuration(seconds: number): string {
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  if (days > 0) {
    return hours > 0 ? `${days} d ${hours} h` : `${days} d`;
  }
  if (hours > 0) {
    return minutes > 0 ? `${hours} h ${minutes} min` : `${hours} h`;
  }
  return `${minutes} min`;
}

/** ISO-8601 duration as in the catalogue: P30D, PT12H, P1DT6H, or "permanent". */
export function formatLevel(level: string): string {
  if (level.toLowerCase() === "permanent") {
    return "permanent";
  }
  const match = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?)?$/i.exec(level);
  if (!match) {
    return level;
  }
  const [, d, h, m] = match;
  return formatDuration(Number(d ?? 0) * 86400 + Number(h ?? 0) * 3600 + Number(m ?? 0) * 60);
}

export const PRIORITY_NAMES: Record<"P1" | "P2" | "P3" | "P4", string> = {
  P1: "Critical",
  P2: "High",
  P3: "Medium",
  P4: "Low",
};

/** A catalogue level in words: "Warning", "Mute 6 h", "Ban permanent". */
export function formatCatalogLevel(level: { kind: "BAN" | "MUTE" | "WARN"; duration: string | null }): string {
  if (level.kind === "WARN") {
    return "Warning";
  }
  return `${level.kind === "BAN" ? "Ban" : "Mute"} ${level.duration ? formatLevel(level.duration) : ""}`.trim();
}

export function ordinal(n: number): string {
  const suffix = n % 10 === 1 && n % 100 !== 11 ? "st" : n % 10 === 2 && n % 100 !== 12 ? "nd"
    : n % 10 === 3 && n % 100 !== 13 ? "rd" : "th";
  return `${n}${suffix}`;
}

/** "no reports", "1 report", "3 reports"; give the plural where adding an s is wrong. */
export function countOf(count: number, noun: string, plural = `${noun}s`): string {
  return count === 0 ? `no ${plural}` : count === 1 ? `1 ${noun}` : `${count.toLocaleString("en-GB")} ${plural}`;
}

export const STATUS_NAMES: Record<CaseStatus, string> = {
  NEW: "New",
  IN_PROGRESS: "In progress",
  WAITING: "Waiting",
  APPROVAL: "Waiting for approval",
  CLOSED: "Closed",
};

export const ORIGIN_NAMES: Record<CaseOrigin, string> = {
  REPORT: "Reports",
  FLAGS: "Anticheat",
  SECURITY_BAN: "Security ban",
  STAFF: "Opened by staff",
  PANOPTES: "Panoptes",
};

export const RESOLUTION_NAMES: Record<Resolution, string> = {
  JUSTIFIED: "Justified",
  UNJUSTIFIED: "Unjustified",
  UNCLEAR: "Unclear",
};

export const PUNISHMENT_NAMES: Record<PunishmentType, string> = {
  WARN: "Warning",
  KICK: "Kick",
  MUTE: "Mute",
  BAN: "Ban",
  IP_BAN: "IP ban",
  SECURITY_BAN: "Security ban",
};

export const REPORT_CATEGORIES: Record<string, string> = {
  hacking: "Hacking",
  chat: "Chat",
  bug_abuse: "Bug abuse",
  name_or_skin: "Name or skin",
  other: "Other",
};

/** Ends of punishments: "permanent", "when its case is decided", or a date. */
export function formatEnd(type: PunishmentType, endsAt: string | null): string {
  if (type === "KICK" || type === "WARN") {
    return "one-off";
  }
  if (endsAt === null) {
    return type === "SECURITY_BAN" ? "when its case is decided" : "permanent";
  }
  return formatDateTime(endsAt);
}
