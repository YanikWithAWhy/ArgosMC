import {
  FileWarning, Filter, Flag, FolderOpen, Gavel, MessageSquare, MessageSquareText, NotebookPen, Radio, Server, ShieldUser, Skull, Swords,
  Terminal, type LucideIcon,
} from "lucide-react";
import type { TimelineEntry } from "../core/contract";
import { punishmentName, sentence, text } from "../core/words";

/* What the kinds of events are called and look like, the same in the diagram, its key and the story below it. */

export type LaneKey = "reports" | "staff" | "anticheat" | "talk" | "game" | "online";
export type Tone = "soft" | "ink" | "medium" | "high" | "critical";

interface Lane {
  key: LaneKey;
  label: string;
  icon: LucideIcon;
  kinds: TimelineEntry["kind"][];
}

export const LANES: Lane[] = [
  { key: "reports", label: "Reports", icon: MessageSquareText, kinds: ["report", "reported"] },
  { key: "staff", label: "Staff", icon: ShieldUser, kinds: ["case", "punishment", "note"] },
  { key: "anticheat", label: "Anticheat", icon: Flag, kinds: ["flag"] },
  { key: "talk", label: "Chat", icon: MessageSquare, kinds: ["chat", "command", "filtered"] },
  { key: "game", label: "Game", icon: Swords, kinds: ["game", "kill"] },
  { key: "online", label: "Visits", icon: Server, kinds: ["session", "switch"] },
];

const LANE_OF = new Map(LANES.flatMap(({ key, kinds }) => kinds.map((kind) => [kind, key] as const)));
export const laneOf = (kind: TimelineEntry["kind"]): LaneKey => LANE_OF.get(kind) ?? "game";

const ICONS: Partial<Record<TimelineEntry["kind"], LucideIcon>> = {
  chat: MessageSquare, command: Terminal, filtered: Filter, game: Swords, kill: Skull, flag: Flag, report: MessageSquareText,
  reported: FileWarning, note: NotebookPen, case: FolderOpen, punishment: Gavel,
};
export const iconOf = (kind: TimelineEntry["kind"]): LucideIcon => ICONS[kind] ?? Radio;

export function toneOf({ kind, data }: TimelineEntry): Tone {
  switch (kind) {
    case "flag": return data.silent === true ? "soft" : "high";
    case "filtered": return "high";
    case "report": return "medium";
    case "punishment": return "critical";
    case "case":
    case "note": return "ink";
    default: return "soft";
  }
}

/** The anticheat sends flags in bundles; everything else happens once. */
export const weightOf = ({ data }: TimelineEntry) => (typeof data.count === "number" ? data.count : 1);

/** An event in a few words, for where there is no room for more. */
export function shortly({ kind, title, data }: TimelineEntry): string {
  switch (kind) {
    case "report":
    case "reported": {
      const about = / for ([\w ]+)$/.exec(title)?.[1];
      return `${kind === "report" ? "Reported" : "Reported someone"}${about ? ` for ${sentence(about).toLowerCase()}` : ""}`;
    }
    case "punishment": return title.endsWith("revoked") ? "Punishment revoked" : punishmentName(text(data.type) ?? title);
    case "note": return data.mark === true ? "Marked moment" : "Note";
    case "case": return title.replace(/: ([A-Z]+)$/, (_, word: string) => `: ${word.toLowerCase()}`);
    case "filtered": return "Panoptes stepped in";
    default: return title;
  }
}
