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
  view_addresses: "Looked at connections",
  view_score_breakdown: "Looked at a score breakdown",
  view_context: "Looked at what happened around a moment",
  catalog_created: "Added a catalogue reason",
  catalog_updated: "Changed a catalogue reason",
  emergency_on: "Switched the emergency mode on",
  emergency_off: "Switched the emergency mode off",
  emergency_expired: "Emergency mode ran out",
  server_added: "Added a server",
  server_token_rotated: "Replaced a server token",
  server_revoked: "Revoked a server",
  staff_role_set: "Gave a role",
  staff_role_removed: "Took a role away",
  role_created: "Created a role",
  role_updated: "Changed a role",
  roles_reordered: "Reordered the roles",
  role_deleted: "Deleted a role",
  staff_role_requested: "Got a higher role from a node",
  staff_role_declined: "Declined a role from a node",
  role_source_changed: "Changed where roles come from",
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

export function formatAuditValue(value: unknown): string {
  if (Array.isArray(value)) {
    // Numbers are punishment ids; anything else, like permissions, stays as it is.
    return value.map((item) => typeof item === "number" ? `#${item}` : String(item)).join(", ") || "none";
  }
  return typeof value === "object" && value !== null ? JSON.stringify(value) : String(value);
}
