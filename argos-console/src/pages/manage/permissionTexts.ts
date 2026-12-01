import {
  Bell, FolderOpen, Gavel, IdCard, Paperclip, Shield, Users, Wrench, type LucideIcon,
} from "lucide-react";
import type { Permission } from "../../api/types";

/** A short name for each permission, for the role editor; the Core's description says the rest. */
export const PERMISSION_TITLES: Record<Permission, string> = {
  "cases.view": "View cases",
  "cases.take": "Take cases",
  "cases.hold": "Hold cases",
  "cases.decide": "Decide cases",
  "cases.assign": "Assign cases",
  "cases.take_over": "Take over cases",
  "cases.correct_others": "Correct verdicts",
  "cases.decide_security_ban": "Decide security bans",
  "score.breakdown": "View score breakdown",
  "flags.view": "View anticheat flags",
  "panoptes.view": "View Panoptes",
  "notes.write": "Write notes",
  "evidence.add": "Add evidence",
  "evidence.remove_any": "Remove evidence",
  "players.connections": "View connections",
  "players.links": "View linked accounts",
  "players.goto": "Go to players",
  "players.moment": "View moments",
  "blackbox.watch": "Watch recordings",
  "punish.kick": "Kick players",
  "punish.mute": "Mute players",
  "punish.security_ban": "Lock accounts",
  "punish.in_game": "Punish in game",
  "punish.permanent": "Ban permanently",
  "punish.ip": "Ban addresses",
  "punish.revoke": "Revoke punishments",
  "punish.revoke_any": "Revoke any punishment",
  "appeals.decide": "Answer appeals",
  "alerts.reports": "Report alerts",
  "alerts.punishments": "Punishment alerts",
  "alerts.flags": "Anticheat alerts",
  "alerts.panoptes": "Panoptes alerts",
  "catalog.edit": "Edit catalogue",
  "emergency.switch": "Switch emergency mode",
  "audit.view": "View audit log",
  "servers.manage": "Manage servers",
  "status.view": "View status",
  "panoptes.manage": "Manage Panoptes",
  "panoptes.commands": "Run server commands",
  "notifications.manage": "Manage notifications",
  "staff.manage": "Manage staff",
  "waves.skip": "Punish at once",
  "waves.manage": "Manage ban waves",
};

/**
 * Permissions that destroy, lock out or overrule, with what to know before giving them. The editor marks them, and
 * shows the text once one is switched on.
 */
export const DESTRUCTIVE: Partial<Record<Permission, string>> = {
  "cases.correct_others": "Changing a verdict also takes back the punishments it issued.",
  "evidence.remove_any": "A removed screenshot or clip is gone for good.",
  "punish.security_ban": "The lock takes effect at once, before anyone has looked at the case.",
  "punish.in_game": "These punishments skip the case and the evidence the Console shows.",
  "punish.permanent": "A wrong permanent ban stays until someone revokes it.",
  "punish.ip": "An IP ban also locks out everyone else who connects from that address.",
  "punish.revoke_any": "This also undoes punishments of higher ranks, Manager's included.",
  "emergency.switch": "While it is on, staff with Punish in game punish without a case.",
  "catalog.edit": "Every later verdict gives the changed punishments.",
  "servers.manage": "A token speaks for its server, so only Manager hands them out.",
  "panoptes.manage": "Panoptes rules act on every player by themselves, up to punishments.",
  "panoptes.commands": "Console commands on the game servers are as good as being an operator there.",
  "waves.manage": "A wave carries out every waiting verdict at once.",
  "staff.manage": "Whoever has it can give any role, their own included; that is why only Manager has it.",
};

const TOPIC_ICONS: Record<string, LucideIcon> = {
  General: IdCard,
  Cases: FolderOpen,
  "Notes and evidence": Paperclip,
  Players: Users,
  Punishments: Gavel,
  "Alerts in game": Bell,
  Administration: Wrench,
};

export const topicIcon = (topic: string): LucideIcon => TOPIC_ICONS[topic] ?? Shield;
