import {
  Activity, Bell, BookText, FolderOpen, Gavel, LayoutDashboard, MessageCircleWarning, Radar, ScanSearch, ScrollText, Server,
  ShieldCheck, Siren, UserSearch, UsersRound, Waves, type LucideIcon,
} from "lucide-react";
import type { Permission } from "../core/contract";
import { search } from "../core/http";

export interface Place {
  to: string;
  label: string;
  icon: LucideIcon;
  /** Any one of these permissions opens it. Without them, it is open to everyone who may sign in. */
  needs?: Permission[];
  /** More words people may search for. */
  also?: string;
}

/** The Console's sections follow the work: watch, respond, investigate, detect, automate, administer. */
export const PLACES: { group: string; places: Place[] }[] = [
  {
    group: "Monitor",
    places: [{ to: "/", label: "Overview", icon: LayoutDashboard, also: "dashboard home" }],
  },
  {
    group: "Respond",
    places: [
      { to: "/cases", label: "Cases", icon: FolderOpen, needs: ["cases.view"], also: "queue incidents reports" },
      { to: "/appeals", label: "Appeals", icon: MessageCircleWarning, needs: ["cases.view"], also: "unban" },
      { to: "/punishments", label: "Punishments", icon: Gavel, needs: ["cases.view"], also: "bans mutes warnings" },
    ],
  },
  {
    group: "Investigate",
    places: [
      { to: "/players", label: "Players", icon: UserSearch, needs: ["cases.view"], also: "search uuid" },
      { to: "/manage/audit", label: "Audit log", icon: ScrollText, needs: ["audit.view"], also: "history who did" },
    ],
  },
  {
    group: "Detect",
    places: [
      { to: "/manage/checks", label: "Anticheat checks", icon: Radar, needs: ["cases.view"], also: "false alarms grim" },
      { to: "/manage/panoptes", label: "Panoptes rules", icon: ScanSearch, needs: ["panoptes.view", "panoptes.manage"], also: "chat filter word lists automation" },
    ],
  },
  {
    group: "Automate",
    places: [
      { to: "/manage/waves", label: "Ban waves", icon: Waves, needs: ["waves.manage"], also: "schedule" },
      { to: "/manage/emergency", label: "Emergency mode", icon: Siren, needs: ["emergency.switch"], also: "in-game punishments" },
      { to: "/manage/notifications", label: "Discord", icon: Bell, needs: ["notifications.manage"], also: "webhooks notifications" },
    ],
  },
  {
    group: "Administer",
    places: [
      { to: "/manage/catalog", label: "Catalogue", icon: BookText, also: "reasons catalog punishments" },
      { to: "/manage/staff", label: "Team", icon: UsersRound, needs: ["staff.manage"], also: "staff accounts access" },
      { to: "/manage/roles", label: "Roles", icon: ShieldCheck, needs: ["staff.manage"], also: "permissions rank" },
      { to: "/manage/servers", label: "Servers", icon: Server, needs: ["servers.manage"], also: "token agent gateway proxy" },
      { to: "/manage/status", label: "Status", icon: Activity, needs: ["status.view"], also: "health core database" },
    ],
  },
];

type May = (permission: Permission) => boolean;

export const mayOpen = ({ needs }: Place, may: May) => !needs || needs.some(may);

/** One punishment has no page of its own; the list of all of them finds it by its ban ID. */
export const punishmentPage = (id: number | string) => `/punishments${search({ filter: "all", q: `#${id}` })}`;

/** The same for what is known about one check. @param name the anticheat and its check, as in "grim Reach" */
export const checkPage = (name: string) => `/manage/checks${search({ q: name })}`;

/** The section an address belongs to: "/manage/roles/new" is part of "/manage/roles". */
export const placeOf = (pathname: string): Place | undefined =>
  PLACES.flatMap(({ places }) => places).find(({ to }) => pathname === to || (to !== "/" && pathname.startsWith(`${to}/`)));
