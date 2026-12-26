import { useSyncExternalStore } from "react";

const exact = new Intl.DateTimeFormat("en", { dateStyle: "medium", timeStyle: "medium", hourCycle: "h23" });
const dayAndTime = new Intl.DateTimeFormat("en", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit", hourCycle: "h23" });
const yearDayAndTime = new Intl.DateTimeFormat("en", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", hourCycle: "h23" });
const dayOnly = new Intl.DateTimeFormat("en", { day: "numeric", month: "short", year: "numeric" });
const weekday = new Intl.DateTimeFormat("en", { weekday: "short", day: "numeric", month: "short" });
const clock = new Intl.DateTimeFormat("en", { hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23" });
const shortClock = new Intl.DateTimeFormat("en", { hour: "2-digit", minute: "2-digit", hourCycle: "h23" });

const MINUTE = 60;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

export const exactTime = (at: string | number | Date) => exact.format(new Date(at));
export const dayName = (at: string | number | Date) => weekday.format(new Date(at));
export const dateOnly = (at: string | number | Date) => dayOnly.format(new Date(at));
export const clockTime = (at: string | number | Date) => clock.format(new Date(at));
export const clockMinutes = (at: string | number | Date) => shortClock.format(new Date(at));
export function moment(at: string | number | Date): string {
  const date = new Date(at);
  return (date.getFullYear() === new Date().getFullYear() ? dayAndTime : yearDayAndTime).format(date);
}

/** "4 min", "3 h 20 min", "12 days": how long something lasts, in at most two units. */
export function span(seconds: number): string {
  const s = Math.max(0, Math.round(seconds));
  if (s < MINUTE) {
    return `${s} s`;
  }
  if (s < HOUR) {
    return `${Math.floor(s / MINUTE)} min`;
  }
  if (s < DAY) {
    const minutes = Math.floor((s % HOUR) / MINUTE);
    return `${Math.floor(s / HOUR)} h${minutes && s < 10 * HOUR ? ` ${minutes} min` : ""}`;
  }
  const days = Math.floor(s / DAY);
  const hours = Math.floor((s % DAY) / HOUR);
  return `${days} ${days === 1 ? "day" : "days"}${hours && days < 3 ? ` ${hours} h` : ""}`;
}

/** Length of a punishment, exact: 30 days, 12 hours. */
export function punishmentLength(seconds: number | null): string {
  if (seconds === null) {
    return "permanent";
  }
  for (const [size, one] of [[DAY, "day"], [HOUR, "hour"], [MINUTE, "minute"]] as const) {
    if (seconds >= size && seconds % size === 0) {
      const count = seconds / size;
      return `${count} ${one}${count === 1 ? "" : "s"}`;
    }
  }
  return span(seconds);
}

const ISO = /^P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$/;

/** Seconds of an ISO-8601 duration as the catalogue stores them; null for anything else. */
export function isoSeconds(duration: string): number | null {
  const parts = ISO.exec(duration);
  if (!parts) {
    return null;
  }
  const [, weeks = 0, days = 0, hours = 0, minutes = 0, seconds = 0] = parts.map((part) => Number(part ?? 0));
  return weeks * 7 * DAY + days * DAY + hours * HOUR + minutes * MINUTE + seconds;
}

// One clock for the whole page, so a hundred rows do not run a hundred timers.
const listeners = new Set<() => void>();
let now = Date.now();
let timer: number | undefined;

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  if (timer === undefined) {
    now = Date.now();
    timer = window.setInterval(() => {
      now = Date.now();
      listeners.forEach((one) => one());
    }, 15_000);
  }
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      window.clearInterval(timer);
      timer = undefined;
    }
  };
}

export const useNow = () => useSyncExternalStore(subscribe, () => now);

export function since(at: string | number, reference: number): string {
  const seconds = (reference - new Date(at).getTime()) / 1000;
  return seconds < 45 ? "just now" : `${span(seconds)} ago`;
}

/** How long ago, with the exact time on hover. */
export function Ago({ at, bare }: { at: string; bare?: boolean }) {
  const reference = useNow();
  const text = since(at, reference);
  return <time dateTime={at} title={exactTime(at)} className="nowrap">{bare ? text.replace(" ago", "") : text}</time>;
}

/** How much time is left, or that it is over. */
export function Left({ until, over = "over" }: { until: string; over?: string }) {
  const reference = useNow();
  const seconds = (new Date(until).getTime() - reference) / 1000;
  return (
    <time dateTime={until} title={exactTime(until)} className="nowrap">
      {seconds <= 0 ? over : `${seconds < MINUTE ? "under 1 min" : span(seconds)} left`}
    </time>
  );
}

export function When({ at }: { at: string }) {
  return <time dateTime={at} title={exactTime(at)} className="nowrap">{moment(at)}</time>;
}

/** The value of an <input type="datetime-local"> for a moment, in the viewer's time zone. */
export function localInput(at: Date): string {
  const pad = (value: number) => String(value).padStart(2, "0");
  return `${at.getFullYear()}-${pad(at.getMonth() + 1)}-${pad(at.getDate())}T${pad(at.getHours())}:${pad(at.getMinutes())}`;
}
