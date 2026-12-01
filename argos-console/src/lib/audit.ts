/** Readable names for the actions of the audit log; unknown ones show their key with spaces. */
const ACTION_NAMES: Record<string, string> = {
  case_opened: "Opened a case",
  case_assigned: "Assigned a case",
  case_on_hold: "Put a case on hold",
  case_resumed: "Resumed a case",
  case_verdict: "Gave a verdict",
  case_reopened: "Corrected a verdict",
  note_added: "Wrote a note",
  punish: "Punished in game",
  kick: "Kicked",
  quick_mute: "Muted",
  security_ban: "Locked the account with a security ban",
  revoke: "Revoked a punishment",
  appeal_decided: "Answered an appeal",
  view_addresses: "Looked at connections",
  view_links: "Looked at linked accounts",
  view_score_breakdown: "Looked at a score breakdown",
  view_context: "Opened “Around this moment”",
  panoptes_punished: "Punished automatically (Panoptes)",
  panoptes_kicked: "Kicked automatically (Panoptes)",
  panoptes_muted: "Muted automatically (Panoptes)",
  panoptes_rule_created: "Added a Panoptes rule",
  panoptes_rule_updated: "Changed a Panoptes rule",
  panoptes_rule_deleted: "Deleted a Panoptes rule",
  panoptes_rule_moved: "Moved a Panoptes rule",
  panoptes_case_opened: "Opened a case automatically (Panoptes)",
  panoptes_list_added: "Added a word list",
  panoptes_list_changed: "Changed a word list",
  panoptes_list_removed: "Removed a word list",
  notification_webhook_created: "Added a Discord webhook",
  notification_webhook_updated: "Changed a Discord webhook",
  notification_webhook_deleted: "Deleted a Discord webhook",
  notification_webhook_tested: "Sent a test to a Discord webhook",
  verdict_approval_requested: "Asked for a second approval",
  verdict_approved: "Approved a permanent ban",
  verdict_approval_declined: "Declined a permanent ban",
  verdict_approval_withdrawn: "Withdrew a verdict waiting for approval",
  verdict_queued_for_wave: "Gave a verdict for the ban wave",
  verdict_issued_before_wave: "Punished before the ban wave",
  verdict_wave_withdrawn: "Withdrew a verdict waiting for the ban wave",
  verdict_wave_dropped: "Dropped a verdict from the ban wave",
  ban_wave: "Ran a ban wave",
  ban_waves_changed: "Changed the ban waves",
  evidence_added: "Added a screenshot or clip",
  evidence_removed: "Removed a screenshot or clip",
  blackbox_watched: "Watched a blackbox recording in game",
  console_passkey_added: "Added a passkey",
  console_passkey_removed: "Removed a passkey",
  catalog_created: "Added a catalogue reason",
  catalog_updated: "Changed a catalogue reason",
  emergency_on: "Switched the emergency mode on",
  emergency_off: "Switched the emergency mode off",
  emergency_expired: "Emergency mode ran out",
  server_added: "Added a server",
  server_token_rotated: "Replaced a server token",
  server_revoked: "Revoked a server",
  server_actor_refused: "Refused a server speaking for someone not on it",
  staff_role_set: "Gave a role",
  staff_role_removed: "Took a role away",
  role_created: "Created a role",
  role_updated: "Changed a role",
  roles_reordered: "Reordered the roles",
  role_deleted: "Deleted a role",
  staff_role_requested: "Got a higher role from a node",
  staff_role_declined: "Declined a role from a node",
  role_source_changed: "Changed the source of roles",
  console_game_check_changed: "Changed the confirmation in game",
  console_setup_link: "Asked for a setup link",
  console_account_created: "Set up a Console account",
  console_account_approved: "Approved a Console account",
  console_account_locked: "Locked a Console account",
  console_account_unlocked: "Unlocked a Console account",
  console_account_reset: "Reset a Console account",
  console_login: "Logged in",
  console_login_failed: "Failed to log in",
  console_confirm_rejected: "Rejected a login in game",
  console_logout: "Logged out",
  console_logout_others: "Ended all other sessions",
  console_session_ended: "Ended a session",
  console_step_up: "Confirmed with a code",
  console_password_changed: "Changed the password",
  console_backup_codes: "Made new backup codes",
  console_backup_code_used: "Used a backup code",
};

export const actionName = (action: string) => ACTION_NAMES[action] ?? action.replaceAll("_", " ");

/** The topics the audit log groups its actions by, in the order the filter offers them. */
export const AUDIT_TOPICS = ["Cases", "Punishments", "Ban waves", "Panoptes", "Looking at data", "Staff and roles",
  "Console accounts", "Settings", "Other"] as const;
export type AuditTopic = (typeof AUDIT_TOPICS)[number];

/** Which topic an action belongs to, by its key; the first rule that matches wins. */
const TOPIC_RULES: [RegExp, AuditTopic][] = [
  [/^(verdict_queued_for_wave|verdict_issued_before_wave|verdict_wave_.*|ban_wave|ban_waves_changed)$/, "Ban waves"],
  [/^(case_.*|note_added|evidence_.*|verdict_approval_.*|verdict_approved)$/, "Cases"],
  [/^(punish|kick|quick_mute|security_ban|revoke|appeal_decided)$/, "Punishments"],
  [/^panoptes_/, "Panoptes"],
  [/^(view_.*|blackbox_watched)$/, "Looking at data"],
  [/^(staff_.*|role_.*|roles_reordered|console_game_check_changed)$/, "Staff and roles"],
  [/^console_/, "Console accounts"],
  [/^(catalog_.*|emergency_.*|server_.*|notification_webhook_.*)$/, "Settings"],
];

export const topicOf = (action: string): AuditTopic =>
  TOPIC_RULES.find(([pattern]) => pattern.test(action))?.[1] ?? "Other";

export function formatAuditValue(value: unknown): string {
  if (Array.isArray(value)) {
    // Numbers are punishment ids; anything else, like permissions, stays as it is.
    return value.map((item) => typeof item === "number" ? `#${item}` : String(item)).join(", ") || "none";
  }
  return typeof value === "object" && value !== null ? JSON.stringify(value) : String(value);
}
