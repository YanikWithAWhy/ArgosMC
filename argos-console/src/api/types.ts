// What the Core's Console API sends, see dev.argos.core.console.api.Views. Times are ISO strings in UTC.

/** What a staff role allows, see dev.argos.core.staff.Permission. */
export type Permission =
  | "cases.view" | "cases.take" | "cases.hold" | "cases.decide" | "cases.assign" | "cases.take_over"
  | "cases.correct_others" | "cases.decide_security_ban" | "score.breakdown"
  | "notes.write" | "evidence.add" | "evidence.remove_any"
  | "panoptes.view" | "players.connections" | "players.links" | "players.goto" | "players.moment" | "blackbox.watch"
  | "punish.kick" | "punish.mute" | "punish.security_ban" | "punish.in_game" | "punish.permanent" | "punish.ip"
  | "punish.revoke" | "punish.revoke_any" | "waves.skip" | "appeals.decide"
  | "alerts.reports" | "alerts.punishments" | "alerts.flags" | "alerts.panoptes"
  | "catalog.edit" | "emergency.switch" | "audit.view" | "servers.manage" | "status.view" | "panoptes.manage"
  | "panoptes.commands" | "notifications.manage" | "waves.manage"
  | "staff.manage";
export type Priority = "P1" | "P2" | "P3" | "P4";
export type CaseStatus = "NEW" | "IN_PROGRESS" | "WAITING" | "APPROVAL" | "CLOSED";
export type CaseOrigin = "REPORT" | "FLAGS" | "SECURITY_BAN" | "STAFF" | "PANOPTES";
export type Resolution = "JUSTIFIED" | "UNJUSTIFIED" | "UNCLEAR";
export type PunishmentType = "WARN" | "KICK" | "MUTE" | "BAN" | "IP_BAN" | "SECURITY_BAN";
export type PunishmentSource = "CONSOLE" | "INGAME" | "EMERGENCY" | "PANOPTES";
export type AccountStatus = "PENDING" | "ACTIVE" | "LOCKED";
export type ReasonKind = "BAN" | "MUTE" | "WARN";

export interface PlayerRef {
  id: string;
  name: string;
}

export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  pageSize: number;
}

export interface Me {
  id: string;
  name: string;
  /** Name of the role */
  role: string;
  rank: number;
  /** Manager, who has every permission */
  owner: boolean;
  permissions: Permission[];
  /** How the own role's permissions are weighed */
  rules: RoleRules;
  stepUpUntil: string | null;
  sessionExpiresAt: string;
}

/** How the rank of the one acting compares with the other's, see dev.argos.core.staff.RankRule. */
export type RankRule = "HIGHER" | "SAME_OR_HIGHER" | "ANY" | "NONE";

/** How a role's permissions are weighed where ranks or timing matter, see dev.argos.core.staff.RoleRules. */
export interface RoleRules {
  correctionMinutes: number;
  correctOthers: RankRule;
  revoke: RankRule;
  revokeOwnAnytime: boolean;
  handTo: RankRule;
  takeOverFrom: RankRule;
  punishStaff: RankRule;
  approvedBy: RankRule;
  decideUnassigned: boolean;
  answerOwnAppeals: boolean;
}

/** The rules Argos always had, for a new role. */
export const DEFAULT_RULES: RoleRules = {
  correctionMinutes: 5,
  correctOthers: "HIGHER",
  revoke: "HIGHER",
  revokeOwnAnytime: false,
  handTo: "SAME_OR_HIGHER",
  takeOverFrom: "ANY",
  punishStaff: "HIGHER",
  approvedBy: "SAME_OR_HIGHER",
  decideUnassigned: false,
  answerOwnAppeals: true,
};

export interface Emergency {
  since: string;
  until: string;
  enabledBy: PlayerRef;
  justification: string;
}

export interface Factor {
  key: string;
  points: number;
  detail: string;
  urgency: boolean;
}

export interface CaseRow {
  id: number;
  player: PlayerRef;
  status: CaseStatus;
  origin: CaseOrigin;
  priority: Priority;
  score: number;
  risk: number;
  urgency: number;
  assignee: PlayerRef | null;
  reports: number;
  flags: number;
  securityBan: boolean;
  online: boolean;
  openedAt: string;
  decidedAt: string | null;
  resolution: Resolution | null;
  waitingFor: string | null;
  waitingUntil: string | null;
  /** A verdict that bans permanently waits for a second person */
  awaitingApproval: boolean;
  /** A verdict waits for the next ban wave */
  awaitingWave: boolean;
}

export interface Report {
  id: number;
  reporter: PlayerRef;
  category: string;
  comment: string | null;
  server: string | null;
  createdAt: string;
  evidence: unknown;
  caseId: number | null;
  target: PlayerRef;
}

export interface CheckSummary {
  source: string;
  check: string;
  clusters: number;
  flags: number;
  maxViolations: number;
  lastAt: string;
  /** All of these flags came from an own check in silent mode; they count for nothing yet. */
  silent: boolean;
}

export type CheckVerdict = "COLLECTING" | "READY" | "GOOD" | "TOO_MANY_FALSE_ALARMS";

/** One check on the Checks page: recent flags and how the cases of flagged players were decided. */
export interface CheckStats {
  source: string;
  check: string;
  silent: boolean;
  flags: number;
  players: number;
  lastAt: string | null;
  justified: number;
  unjustified: number;
  unclear: number;
  /** Justified verdicts for other reasons than cheating; they count neither way */
  otherReasons: number;
  /** Players flagged in the last 30 days whom no case judges */
  unreviewed: number;
  falseAlarmRate: number | null;
  verdict: CheckVerdict;
  minDecided: number;
  maxFalseAlarmRate: number;
}

/** A player a check flagged lately whom no case judges yet. */
export interface UnreviewedPlayer {
  player: PlayerRef;
  flags: number;
  firstAt: string;
  lastAt: string;
  online: boolean;
}

/** What a rule of Panoptes waits for, see dev.argos.protocol.rpc.PanoptesRules. */
export type PanoptesTrigger = "chat" | "private" | "sign" | "book" | "command" | "join" | "flag" | "report"
  | "kill" | "death" | "gamemode" | "teleport" | "punished" | "lifted";

export type PanoptesConditionType =
  | "all" | "any" | "words" | "contains" | "pattern" | "links" | "caps" | "repeat" | "flood" | "length" | "count"
  | "time" | "playtime" | "first_seen" | "punishments" | "reports" | "banned_alt" | "staff" | "permission" | "server" | "world" | "gamemode"
  | "detail";

/** One condition; which fields count depends on the type. */
export interface PanoptesCondition {
  type: PanoptesConditionType;
  not?: boolean;
  of?: PanoptesCondition[];
  values?: string[];
  text?: string;
  count?: number;
  seconds?: number;
  minutes?: number;
  percent?: number;
  hours?: number;
  days?: number;
  below?: boolean;
  /** For a count: only the times with this trigger's detail, e.g. kills of the same victim */
  sameDetail?: boolean;
  from?: string;
  to?: string;
}

export type PanoptesActionType =
  | "warn" | "censor" | "block" | "shadow" | "message" | "slow" | "notify" | "open_case" | "punish" | "command"
  | "reset_count" | "stop" | "kick" | "mute" | "record";

export interface PanoptesAction {
  type: PanoptesActionType;
  text?: string;
  reasonId?: number | null;
  seconds?: number;
  minutes?: number;
}

/** Either a condition with its branches, or an action. */
export interface PanoptesBlock {
  if?: PanoptesCondition;
  then?: PanoptesBlock[];
  else?: PanoptesBlock[];
  do?: PanoptesAction;
}

export interface PanoptesRule {
  id: number;
  name: string;
  triggers: PanoptesTrigger[];
  blocks: PanoptesBlock[];
  enabled: boolean;
  testMode: boolean;
}

export interface PanoptesList {
  id: number;
  kind: "BUILTIN" | "URL" | "UPLOAD" | "OWN";
  name: string;
  language: string | null;
  url: string | null;
  enabled: boolean;
  size: number;
  /** Only for the own words */
  words: string[] | null;
  fetchedAt: string | null;
  error: string | null;
}

export interface PanoptesOverview {
  rules: PanoptesRule[];
  lists: PanoptesList[];
  mayManage: boolean;
  /** Whether the user may give rules console commands */
  mayCommand: boolean;
}

export interface PanoptesHit {
  id: number;
  at: string;
  player: PlayerRef;
  server: string | null;
  ruleId: number | null;
  rule: string;
  trigger: PanoptesTrigger;
  text: string | null;
  detail: string | null;
  testMode: boolean;
  /** What the rule did, or would have done in test mode */
  actions: PanoptesAction[];
  caseId: number | null;
}

export interface PanoptesHits {
  hits: PanoptesHit[];
  next: number | null;
}

export interface CaseEvent {
  id: number;
  at: string;
  actor: PlayerRef | null;
  kind: string;
  details: Record<string, unknown> | null;
}

export interface Note {
  id: number;
  author: PlayerRef;
  body: string;
  caseId: number | null;
  /** The moment of the player's activity a mark points at; null for a plain note. */
  moment: string | null;
  createdAt: string;
}

export interface PunishmentRow {
  id: number;
  player: PlayerRef;
  type: PunishmentType;
  reasons: string[];
  justification: string;
  issuedBy: PlayerRef | null;
  issuerRole: string | null;
  source: PunishmentSource;
  caseId: number | null;
  startsAt: string;
  endsAt: string | null;
  revokedAt: string | null;
  revokedBy: PlayerRef | null;
  revokeReason: string | null;
  active: boolean;
  mayRevoke: boolean;
}

export interface CaseDetail {
  summary: CaseRow;
  justification: string | null;
  decidedBy: PlayerRef | null;
  correctableUntil: string | null;
  player: PlayerProfile;
  reports: Report[];
  flags: CheckSummary[];
  punishments: PunishmentRow[];
  events: CaseEvent[];
  notes: Note[];
  approval: Approval | null;
  /** What the viewer may do with the case now, by the Core's rules */
  actions: CaseActions;
  /** A verdict waiting for the next ban wave */
  wave: WaveVerdict | null;
  /** When the next ban wave runs; null while ban waves are off */
  nextBanWave: string | null;
  /** The viewer follows the case: news about it comes to their bell */
  following: boolean;
}

export interface WaveVerdict {
  decidedBy: PlayerRef;
  decidedAt: string;
  punishments: VerdictPreview[];
  ipBan: boolean;
  justification: string;
  /** Why the last wave could not carry it out */
  failure: string | null;
  mine: boolean;
  mayPunishNow: boolean;
  mayDrop: boolean;
}

export type Weekday = "MONDAY" | "TUESDAY" | "WEDNESDAY" | "THURSDAY" | "FRIDAY" | "SATURDAY" | "SUNDAY";

export interface BanWaveSettings {
  enabled: boolean;
  days: Weekday[];
  /** "18:00" */
  from: string;
  to: string;
  zone: string;
  nextAt: string | null;
}

export interface QueuedVerdict {
  caseId: number;
  player: PlayerRef;
  decidedBy: PlayerRef;
  decidedAt: string;
  reasons: string[];
  ipBan: boolean;
  failure: string | null;
}

export interface WaveRun {
  at: string;
  /** Who started it early; null for the schedule */
  by: PlayerRef | null;
  trigger: "schedule" | "manual" | "switched_off" | null;
  issued: number;
  failed: number;
}

export interface BanWaves {
  settings: BanWaveSettings;
  queue: QueuedVerdict[];
  recent: WaveRun[];
}

export interface CaseActions {
  take: boolean;
  takeOver: boolean;
  giveBack: boolean;
  assign: boolean;
  hold: boolean;
  decide: boolean;
  /** Approve or decline the verdict waiting for approval, which the viewer has taken */
  review: boolean;
}

export interface Approval {
  requestedBy: PlayerRef;
  requestedAt: string;
  punishments: VerdictPreview[];
  ipBan: boolean;
  justification: string;
  mayApprove: boolean;
  mine: boolean;
}

export interface PlayerRow {
  id: string;
  name: string;
  platform: string;
  lastSeen: string;
  online: boolean;
  openCaseId: number | null;
  banned: boolean;
}

export interface NameChange {
  name: string;
  from: string;
  to: string | null;
}

export interface Client {
  brand: string | null;
  version: string | null;
  locale: string | null;
  seenAt: string;
}

export interface Risk {
  risk: number;
  urgency: number;
  priority: Priority;
}

export interface PlayerProfile {
  id: string;
  name: string;
  platform: string;
  firstSeen: string;
  lastSeen: string;
  playtimeSeconds: number;
  online: boolean;
  server: string | null;
  names: NameChange[];
  client: Client | null;
  risk: Risk;
  openCase: CaseRow | null;
  activePunishments: PunishmentRow[];
  counts: { reportsAgainst: number; reportsFiled: number; punishments: number; cases: number };
  flags: CheckSummary[];
  notes: Note[];
  staffRole: string | null;
}

export type TimelineKind =
  | "session"
  | "punishment"
  | "report"
  | "reported"
  | "flag"
  | "note"
  | "case"
  | "chat"
  | "command"
  /** Moving to another game server, as the proxy saw it */
  | "switch"
  /** Deaths, game mode changes, teleports, dropped items */
  | "game"
  /** Someone else's death this player caused; comes with the "game" filter */
  | "kill"
  /** What Panoptes blocked, or would have in test mode */
  | "filtered";

export interface TimelineEntry {
  kind: TimelineKind;
  at: string;
  title: string;
  detail: string | null;
  data: Record<string, unknown>;
}

/** A visit to the network; `servers` in the order the player first joined them. */
export interface SessionSummary {
  startedAt: string;
  endedAt: string | null;
  via: string | null;
  brand: string | null;
  protocol: string | null;
  servers: string[];
  chat: number;
  commands: number;
  game: number;
  flags: number;
  reports: number;
}

export interface Sessions {
  sessions: SessionSummary[];
  next: string | null;
}

export type ContextKind = "chat" | "command" | "join" | "quit" | "game" | "flag" | "report";

export interface ContextEntry {
  at: string;
  kind: ContextKind;
  player: PlayerRef | null;
  title: string | null;
  detail: string | null;
  data: Record<string, unknown>;
}

/** Everything on one server around a moment, and who was there. */
export interface MomentContext {
  server: string;
  at: string;
  from: string;
  to: string;
  present: PlayerRef[];
  entries: ContextEntry[];
  truncated: boolean;
}

export interface Timeline {
  entries: TimelineEntry[];
  next: string | null;
}


/** An account that played from the same internet connection as the player. */
export interface LinkedAccount {
  account: PlayerRef;
  /** From HIGH on, the two count as linked */
  strength: "HIGH" | "MEDIUM" | "LOW";
  /** Since when both had played from a shared connection */
  firstSeen: string;
  /** The last time one of them did */
  lastSeen: string;
  banned: boolean;
  staffRole: string | null;
  openCase: number | null;
}

export interface Address {
  hash: string;
  country: string | null;
  provider: string | null;
  asn: number | null;
  vpn: boolean | null;
  firstSeen: string;
  lastSeen: string;
  sessions: number;
  sharedWith: number;
}

export interface Level {
  kind: ReasonKind;
  /** ISO-8601 like P30D or PT6H, or "permanent"; null for a warning */
  duration: string | null;
}

export interface CatalogReason {
  id: number;
  code: string;
  name: string;
  /** Name of the reason's icon, see ui/ReasonIcon; null for the default */
  icon: string | null;
  /** What the 1st, 2nd, 3rd... offence brings; the last level repeats. */
  levels: Level[];
  description: string | null;
  sortOrder: number;
  active: boolean;
  /** A justified verdict with this reason confirms the anticheat flags of the case */
  anticheat: boolean;
  /** A justified verdict with this reason waits for the next ban wave while waves are on */
  banWave: boolean;
}

export interface StaffRow {
  id: string;
  name: string;
  role: RoleRef | null;
  account: {
    status: AccountStatus;
    statusReason: string | null;
    createdAt: string;
    approvedAt: string | null;
    lastLoginAt: string | null;
  } | null;
  online: boolean;
  /** A higher role from permission nodes that waits for a Manager, or one a Manager declined */
  request: RoleRequest | null;
  /** Whether the Console lets them in as far as the confirmation in game goes */
  confirmed: boolean;
}

export interface RoleRequest {
  roleId: number;
  role: string;
  status: "PENDING" | "DECLINED";
  server: string | null;
  requestedAt: string;
}

export interface RoleRef {
  id: number;
  name: string;
  rank: number;
  owner: boolean;
}

export interface RoleView extends RoleRef {
  permissions: Permission[];
  members: number;
  /** The part of its permission node after the prefix; null for Manager */
  node: string | null;
  /** Permanent bans by this role wait for a second person */
  secondApproval: boolean;
  rules: RoleRules;
}

export interface PermissionView {
  key: Permission;
  group: string;
  description: string;
  /** false for what only Managers can do */
  assignable: boolean;
}

export type RoleSource = "CONSOLE" | "NODES";

export interface Roles {
  roles: RoleView[];
  permissions: PermissionView[];
  /** Where roles come from: given out here, or from permission nodes on the proxy */
  source: RoleSource;
  /** With roles from nodes: the Console wants each role confirmed in game within 24 hours */
  gameCheck: boolean;
  /** What every role node starts with, e.g. argos.role. */
  nodePrefix: string;
  /** The reserved node after the prefix that recognises wildcards */
  probe: string;
}

/** What switching the source of roles would do. */
export interface SwitchPreview {
  to: RoleSource;
  offlineStaff: number;
  onlineStaff: number;
  pendingRequests: number;
}

/** Someone a case can be handed to. */
export interface Assignee {
  id: string;
  name: string;
  role: string;
  online: boolean;
  openCases: number;
}

export interface Server {
  name: string;
  role: "AGENT" | "GATEWAY";
  platform: string | null;
  platformVersion: string | null;
  pluginVersion: string | null;
  protocolVersion: number | null;
  inGamePunishments: boolean;
  createdAt: string;
  lastSeen: string | null;
  revokedAt: string | null;
  connected: boolean;
}

export interface AuditEntry {
  id: number;
  at: string;
  actor: PlayerRef | null;
  action: string;
  target: PlayerRef | null;
  details: Record<string, unknown> | null;
}

export interface AuditPage {
  entries: AuditEntry[];
  next: number | null;
}

export interface SessionView {
  id: string;
  createdAt: string;
  lastSeenAt: string;
  expiresAt: string;
  userAgent: string | null;
  current: boolean;
}

export interface AccountView {
  id: string;
  name: string;
  role: string;
  backupCodesLeft: number;
  stepUpUntil: string | null;
  sessions: SessionView[];
}

export interface Dashboard {
  openCases: number;
  byPriority: Record<Priority, number>;
  unassigned: number;
  mine: number;
  securityBans: number;
  reportsToday: number;
  flagsLastHour: number;
  playersOnline: number;
  serversConnected: number;
  serversTotal: number;
  emergency: Emergency | null;
  pendingAccess: number | null;
  topCases: CaseRow[];
}

export interface EmergencyState {
  emergency: Emergency | null;
  inGamePunishmentsByConfig: boolean;
}

export interface SearchResult {
  cases: CaseRow[];
  players: PlayerRow[];
  /** The punishment whose ban ID was searched for, if any */
  punishments: PunishmentRow[];
}

/** One punishment a verdict would issue; seconds null = permanent, 0 = warning. */
export interface VerdictPreview {
  kind: ReasonKind;
  seconds: number | null;
  reasons: string[];
  offences: number[];
}

export interface LoginStart {
  challenge: string;
  inGameConfirmation: boolean;
}

export interface SetupStart {
  id: string;
  name: string;
  role: string;
  secret: string;
  otpauthUri: string;
  bootstrapCodeAccepted: boolean;
  expiresAt: string;
}

export interface SetupDone {
  status: AccountStatus;
  backupCodes: string[];
}

export type AppealStatus = "OPEN" | "ACCEPTED" | "REJECTED";

/** An appeal against a ban or mute, as the staff see it. */
export interface Appeal {
  id: number;
  player: PlayerRef;
  /** The appealed punishment; missing if it is gone */
  punishment: PunishmentRow | null;
  source: "WEB" | "INGAME";
  text: string;
  status: AppealStatus;
  reply: string | null;
  /** For staff only */
  note: string | null;
  decidedBy: PlayerRef | null;
  decidedAt: string | null;
  createdAt: string;
}

export interface Appeals {
  appeals: Appeal[];
  open: number;
  /** Whether players can appeal; older appeals stay visible when it is off */
  enabled: boolean;
  mayDecide: boolean;
}

/** What the appeal page shows for a name and punishment ID. */
export interface AppealLookup {
  punishmentId: number;
  type: string;
  reasons: string[];
  endsAt: string | null;
  /** Why it cannot be appealed; only while there is no appeal */
  notAppealable: string | null;
  appeal: AppealState | null;
}

/** What a player sees of their appeal on the appeal page. */
export interface AppealState {
  punishmentId: number;
  type: string;
  status: AppealStatus;
  reply: string | null;
  createdAt: string;
  decidedAt: string | null;
}

/** A Discord webhook; the Core never sends its address back, only which webhook it is. */
export interface NotificationWebhook {
  id: number;
  name: string;
  urlHint: string;
  events: string[];
  enabled: boolean;
  createdAt: string;
  lastSentAt: string | null;
  lastError: string | null;
}

export interface Notifications {
  webhooks: NotificationWebhook[];
  events: { key: string; label: string; description: string }[];
}

/** A screenshot or a clip link at a case. */
export interface Evidence {
  id: number;
  kind: "IMAGE" | "LINK";
  caption: string | null;
  addedBy: PlayerRef;
  addedAt: string;
  width: number | null;
  height: number | null;
  url: string | null;
  provider: "youtube" | "streamable" | "twitch" | "medal" | null;
  videoId: string | null;
  mayDelete: boolean;
}
