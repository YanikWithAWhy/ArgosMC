import type { AuditEntry } from "./contract";
import { RESOLUTION, punishmentName, sentence, shown, text } from "./words";
import type { Resolution } from "./contract";

// What the actions of the audit log mean. The part after the name of whoever did it; "%" stands for whom it was about.
const PHRASE: Record<string, string> = {
  appeal_decided: "answered the appeal of %",
  ban_wave: "ran a ban wave",
  ban_waves_changed: "changed the ban waves",
  blackbox_watched: "watched a recording of %",
  case_assigned: "changed who handles a case of %",
  case_opened: "opened a case for %",
  case_reopened: "opened a case of % again",
  case_verdict: "decided a case of %",
  case_on_hold: "put a case of % on hold",
  case_resumed: "went on with a case of %",
  catalog_created: "added a reason to the catalogue",
  catalog_updated: "changed a reason in the catalogue",
  console_account_approved: "approved the Console access of %",
  console_account_created: "set up Console access",
  console_account_locked: "locked the Console access of %",
  console_account_reset: "reset the Console access of %",
  console_account_unlocked: "unlocked the Console access of %",
  console_backup_code_used: "used a backup code",
  console_backup_codes: "made new backup codes",
  console_confirm_rejected: "refused a login in game",
  console_game_check_changed: "changed whether staff confirm in game",
  console_login: "signed in",
  console_login_failed: "failed to sign in",
  console_logout: "signed out",
  console_logout_others: "ended their other logins",
  console_passkey_added: "added a passkey",
  console_passkey_removed: "removed a passkey",
  console_password_changed: "changed their password",
  console_session_ended: "ended one of their logins",
  console_setup_link: "asked for a setup link",
  console_step_up: "confirmed it was them",
  emergency_expired: "ended emergency mode, its time was up",
  emergency_off: "switched emergency mode off",
  emergency_on: "switched emergency mode on",
  evidence_added: "added evidence about %",
  evidence_removed: "removed evidence about %",
  kick: "kicked %",
  note_added: "wrote a note about %",
  notification_webhook_created: "added a Discord channel",
  notification_webhook_deleted: "removed a Discord channel",
  notification_webhook_tested: "tested a Discord channel",
  notification_webhook_updated: "changed a Discord channel",
  panoptes_case_opened: "opened a case for % after a rule matched",
  panoptes_kicked: "kicked % after a rule matched",
  panoptes_muted: "muted % after a rule matched",
  panoptes_punished: "punished % after a rule matched",
  panoptes_rule_created: "added a Panoptes rule",
  panoptes_rule_updated: "changed a Panoptes rule",
  panoptes_rule_moved: "moved a Panoptes rule",
  panoptes_rule_deleted: "deleted a Panoptes rule",
  panoptes_list_added: "added a word list",
  panoptes_list_changed: "changed a word list",
  panoptes_list_removed: "removed a word list",
  punish: "punished %",
  quick_mute: "muted % for a moment",
  revoke: "revoked a punishment of %",
  role_created: "created a role",
  role_deleted: "deleted a role",
  role_updated: "changed a role",
  role_source_changed: "changed where roles come from",
  roles_reordered: "changed the order of the roles",
  security_ban: "locked % out with a security ban",
  server_added: "added a server",
  server_removed: "took back a server that never connected",
  server_revoked: "revoked a server",
  server_token_rotated: "gave a server a new token",
  server_actor_refused: "was refused: a server named them for an action they may not do",
  staff_role_set: "gave % a role",
  staff_role_removed: "took the role of %",
  staff_role_requested: "asked for a role for %",
  staff_role_declined: "declined the role of %",
  verdict_approval_requested: "asked for a second approval to punish %",
  verdict_approval_declined: "declined the verdict on %",
  verdict_approval_withdrawn: "took back their verdict on %",
  verdict_approved: "approved the verdict on %",
  verdict_queued_for_wave: "decided to punish % with the next ban wave",
  verdict_issued_before_wave: "punished % before the ban wave",
  verdict_wave_withdrawn: "took the verdict on % out of the ban wave",
  verdict_wave_dropped: "dropped the verdict on % from the ban wave",
  view_addresses: "looked at the connections of %",
  view_context: "looked at what happened around %",
  view_links: "looked at the linked accounts of %",
  view_score_breakdown: "looked at why % has their score",
};

export const actionName = (action: string): string => {
  const phrase = PHRASE[action];
  return phrase ? sentence(phrase.replace(/ ?(of|for|about|around|to punish|on|whether)? ?%.*$/, "")) : sentence(action);
};

/** What happened, split where the target's name goes, so the page can link it. */
export function phraseOf({ action, target }: Pick<AuditEntry, "action" | "target">): [string, string] {
  const phrase = PHRASE[action];
  if (!phrase) {
    return [`${sentence(action).toLowerCase()}${target ? ":" : ""} `, ""];
  }
  const [before = "", after = ""] = phrase.split("%");
  return phrase.includes("%") ? [before, after] : [`${phrase}${target ? ", " : ""}`, ""];
}

/** The most telling details in one short line; all of them are in the opened entry. */
export function gist({ details }: AuditEntry): string {
  if (!details) {
    return "";
  }
  const parts = Object.entries(details)
    .filter(([key, value]) => key !== "case" && value !== null && value !== "")
    .slice(0, 3)
    .map(([key, value]) => {
      const plain = text(value);
      if (key === "resolution" && plain) {
        return RESOLUTION[plain as Resolution]?.label ?? plain;
      }
      return key === "type" && plain ? punishmentName(plain) : `${sentence(key).toLowerCase()} ${shown(value)}`;
    });
  return parts.join(", ");
}

export const caseOf = ({ details }: AuditEntry): string | null => (details ? text(details.case) ?? text(details.caseId) : null);
