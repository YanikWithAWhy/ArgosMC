// What the Core's API answers with: the records of dev.argos.core.console.api.Views and its controllers, as JSON.
// Times are ISO-8601 instants in UTC.

type Instant = string;

export type Permission =
  // Cases
  | "cases.view" | "cases.take" | "cases.hold" | "cases.decide" | "cases.assign" | "cases.take_over"
  | "cases.correct_others" | "cases.decide_security_ban" | "score.breakdown" | "panoptes.view"
  // Notes and evidence
  | "notes.write" | "evidence.add" | "evidence.remove_any"
  // Players
  | "players.connections" | "players.links" | "players.goto" | "players.moment" | "blackbox.watch"
  // Punishments
  | "punish.kick" | "punish.mute" | "punish.security_ban" | "punish.in_game" | "punish.permanent" | "punish.ip"
  | "punish.revoke" | "punish.revoke_any" | "waves.skip" | "appeals.decide"
  // Alerts in game
  | "alerts.reports" | "alerts.punishments" | "alerts.flags" | "alerts.panoptes"
  // Administration
  | "catalog.edit" | "emergency.switch" | "waves.manage" | "audit.view" | "servers.manage" | "status.view"
  | "panoptes.manage" | "notifications.manage" | "panoptes.commands" | "staff.manage";

export type Priority = "P1" | "P2" | "P3" | "P4";
export type CaseStatus = "NEW" | "IN_PROGRESS" | "WAITING" | "APPROVAL" | "CLOSED";
export type CaseOrigin = "REPORT" | "FLAGS" | "SECURITY_BAN" | "STAFF" | "PANOPTES";
export type Resolution = "JUSTIFIED" | "UNJUSTIFIED" | "UNCLEAR";
export type PunishmentType = "WARN" | "KICK" | "MUTE" | "BAN" | "IP_BAN" | "SECURITY_BAN";
export type ReasonKind = "WARN" | "MUTE" | "BAN";

/** Anyone Argos knows: a player, or a staff member. */
export interface Person {
  id: string;
  name: string;
}

export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  pageSize: number;
}

// Session -------------------------------------------------------------------------------------------------------

export type RankRule = "HIGHER" | "SAME_OR_HIGHER" | "ANY" | "NONE";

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

export interface Me extends Person {
  role: string;
  rank: number;
  owner: boolean;
  permissions: Permission[];
  rules: RoleRules;
  stepUpUntil: Instant | null;
  sessionExpiresAt: Instant;
}

export interface LoginStart {
  challenge: string;
  inGameConfirmation: boolean;
}

export interface SetupStart extends Person {
  role: string;
  secret: string;
  otpauthUri: string;
  bootstrapCodeAccepted: boolean;
  expiresAt: Instant;
}

export interface SetupDone {
  status: AccountStatus;
  backupCodes: string[];
}

// Onboarding ----------------------------------------------------------------------------------------------------

/** The account the first Manager is about to make. */
export interface NewManager extends Person {
  role: string;
  secret: string;
  otpauthUri: string;
}

export interface Portal {
  /** Whether the bootstrap code opens the onboarding. */
  open: boolean;
  /** Nobody has a Console account yet. */
  first: boolean;
  /** Null before the code was entered. */
  visit: { expiresAt: Instant; player: NewManager | null } | null;
}

export interface Candidate extends Person {
  online: boolean;
  server: string | null;
  lastSeen: Instant;
  hasAccount: boolean;
}

export interface PortalServers {
  /** Where the plugins find the Core. */
  address: string;
  servers: Server[];
}

export type OnboardingStep = "TEAM" | "RULES" | "DONE";

// Cases ---------------------------------------------------------------------------------------------------------

export interface CaseRow {
  id: number;
  player: Person;
  status: CaseStatus;
  origin: CaseOrigin;
  priority: Priority;
  score: number;
  risk: number;
  urgency: number;
  assignee: Person | null;
  reports: number;
  flags: number;
  securityBan: boolean;
  online: boolean;
  openedAt: Instant;
  decidedAt: Instant | null;
  resolution: Resolution | null;
  waitingFor: string | null;
  waitingUntil: Instant | null;
  awaitingApproval: boolean;
  awaitingWave: boolean;
}

export interface Report {
  id: number;
  reporter: Person;
  category: string;
  comment: string | null;
  server: string | null;
  createdAt: Instant;
  evidence: ReportSnapshot | null;
  caseId: number | null;
  target: Person;
}

/** What the server kept of the reported player when the report was sent; every part may be missing. */
export interface ReportSnapshot {
  target?: {
    world?: string;
    x?: number;
    y?: number;
    z?: number;
    ping?: number;
    chat?: { time?: number; message?: string }[];
  };
}

export interface CheckSummary {
  source: string;
  check: string;
  clusters: number;
  flags: number;
  maxViolations: number;
  lastAt: Instant;
  silent: boolean;
}

export interface CaseEvent {
  id: number;
  at: Instant;
  actor: Person | null;
  kind: string;
  details: Record<string, unknown> | null;
}

export interface Note {
  id: number;
  author: Person;
  body: string;
  caseId: number | null;
  moment: Instant | null;
  createdAt: Instant;
}

/** One punishment a verdict issues; `seconds` is null for a permanent one and 0 for a warning. */
export interface PlannedPunishment {
  kind: ReasonKind;
  seconds: number | null;
  reasons: string[];
  offences: number[];
}

export interface Approval {
  requestedBy: Person;
  requestedAt: Instant;
  punishments: PlannedPunishment[];
  ipBan: boolean;
  justification: string;
  mayApprove: boolean;
  mine: boolean;
}

export interface WaveVerdict {
  decidedBy: Person;
  decidedAt: Instant;
  punishments: PlannedPunishment[];
  ipBan: boolean;
  justification: string;
  failure: string | null;
  mine: boolean;
  mayPunishNow: boolean;
  mayDrop: boolean;
}

export interface CaseActions {
  take: boolean;
  takeOver: boolean;
  giveBack: boolean;
  assign: boolean;
  hold: boolean;
  decide: boolean;
  review: boolean;
}

export interface CaseDetail {
  summary: CaseRow;
  justification: string | null;
  decidedBy: Person | null;
  correctableUntil: Instant | null;
  player: PlayerProfile;
  reports: Report[];
  flags: CheckSummary[];
  punishments: PunishmentRow[];
  events: CaseEvent[];
  notes: Note[];
  approval: Approval | null;
  actions: CaseActions;
  wave: WaveVerdict | null;
  nextBanWave: Instant | null;
  following: boolean;
}

export interface Factor {
  key: string;
  points: number;
  detail: string;
  urgency: boolean;
}

export interface Assignee extends Person {
  role: string;
  online: boolean;
  openCases: number;
}

export interface Evidence {
  id: number;
  kind: "IMAGE" | "LINK";
  caption: string | null;
  addedBy: Person;
  addedAt: Instant;
  width: number | null;
  height: number | null;
  url: string | null;
  provider: "youtube" | "streamable" | "twitch" | "medal" | null;
  videoId: string | null;
  mayDelete: boolean;
}

// Players -------------------------------------------------------------------------------------------------------

export interface PlayerRow extends Person {
  platform: string;
  lastSeen: Instant;
  online: boolean;
  openCaseId: number | null;
  banned: boolean;
}

export interface PlayerProfile extends Person {
  platform: string;
  firstSeen: Instant;
  lastSeen: Instant;
  playtimeSeconds: number;
  online: boolean;
  server: string | null;
  names: { name: string; from: Instant; to: Instant | null }[];
  client: { brand: string | null; version: string | null; locale: string | null; seenAt: Instant } | null;
  risk: { risk: number; urgency: number; priority: Priority };
  openCase: CaseRow | null;
  activePunishments: PunishmentRow[];
  counts: { reportsAgainst: number; reportsFiled: number; punishments: number; cases: number };
  flags: CheckSummary[];
  notes: Note[];
  staffRole: string | null;
}

/** The kinds the timeline can be asked for; `kill` comes along with `game`. */
export type TimelineKind = "session" | "switch" | "chat" | "command" | "game" | "flag" | "report" | "reported"
  | "filtered" | "note" | "case" | "punishment";

export interface TimelineEntry {
  kind: TimelineKind | "kill";
  at: Instant;
  title: string;
  detail: string | null;
  data: Record<string, unknown>;
}

export interface Timeline {
  entries: TimelineEntry[];
  next: Instant | null;
}

export interface Visit {
  startedAt: Instant;
  endedAt: Instant | null;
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

export interface Visits {
  sessions: Visit[];
  next: Instant | null;
}

export interface Surroundings {
  server: string;
  at: Instant;
  from: Instant;
  to: Instant;
  present: Person[];
  entries: {
    at: Instant;
    kind: "chat" | "command" | "join" | "quit" | "game" | "flag" | "report";
    player: Person | null;
    title: string | null;
    detail: string | null;
    data: Record<string, unknown>;
  }[];
  truncated: boolean;
}

export interface LinkedAccount {
  account: Person;
  strength: "HIGH" | "MEDIUM" | "LOW";
  firstSeen: Instant;
  lastSeen: Instant;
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
  firstSeen: Instant;
  lastSeen: Instant;
  sessions: number;
  sharedWith: number;
}

export interface RecordingSummary {
  id: number;
  at: Instant;
  server: string;
  trigger: "flag" | "report" | "panoptes";
  detail: string | null;
  hits: number;
  replay: boolean;
}

export interface Recording {
  id: number;
  player: Person;
  at: Instant;
  server: string;
  trigger: string;
  detail: string | null;
  data: {
    world?: string;
    start?: number;
    end?: number;
    players?: number;
    entities?: number;
    /** `t` is milliseconds after `start` */
    hits?: Hit[];
    hurt?: Hit[];
    chat?: { time?: number; message?: string }[];
  };
}

export interface Hit {
  t: number;
  other?: string;
  entity?: string;
  distance?: number;
  damage?: number;
}

export interface ReplayState {
  state: "none" | "preparing" | "ready" | "watching" | "failed" | string;
  progress: number;
  server: string | null;
  message: string | null;
}

// Punishments and appeals ---------------------------------------------------------------------------------------

export interface PunishmentRow {
  id: number;
  player: Person;
  type: PunishmentType;
  reasons: string[];
  justification: string;
  issuedBy: Person | null;
  issuerRole: string | null;
  source: "CONSOLE" | "INGAME" | "EMERGENCY" | "PANOPTES";
  caseId: number | null;
  startsAt: Instant;
  endsAt: Instant | null;
  revokedAt: Instant | null;
  revokedBy: Person | null;
  revokeReason: string | null;
  active: boolean;
  mayRevoke: boolean;
}

export type AppealStatus = "OPEN" | "ACCEPTED" | "REJECTED";

export interface Appeal {
  id: number;
  player: Person;
  punishment: PunishmentRow | null;
  source: "WEB" | "INGAME";
  text: string;
  status: AppealStatus;
  reply: string | null;
  note: string | null;
  decidedBy: Person | null;
  decidedAt: Instant | null;
  createdAt: Instant;
}

export interface Appeals {
  appeals: Appeal[];
  open: number;
  enabled: boolean;
  mayDecide: boolean;
}

/** The public appeal page. `own` is there once the visitor entered the code from their ban screen. */
export interface AppealPage {
  enabled: boolean;
  own: { name: string; punishments: OwnPunishment[] } | null;
}

/** A punishment as the punished player sees it. */
export interface OwnPunishment {
  id: number;
  type: PunishmentType;
  reasons: string[];
  startsAt: Instant;
  endsAt: Instant | null;
  active: boolean;
  /** Why it cannot be appealed, while there is no appeal yet */
  notAppealable: string | null;
  appeal: OwnAppeal | null;
}

export interface OwnAppeal {
  status: AppealStatus;
  text: string;
  reply: string | null;
  createdAt: Instant;
  decidedAt: Instant | null;
}

export interface Level {
  kind: ReasonKind;
  /** ISO-8601 like P30D, or "permanent"; null for a warning */
  duration: string | null;
}

export interface Reason {
  id: number;
  code: string;
  name: string;
  icon: string | null;
  levels: Level[];
  description: string | null;
  sortOrder: number;
  active: boolean;
  anticheat: boolean;
  banWave: boolean;
}

// Overview ------------------------------------------------------------------------------------------------------

export interface Emergency {
  since: Instant;
  until: Instant;
  enabledBy: Person;
  justification: string;
}

export interface EmergencyState {
  emergency: Emergency | null;
  inGamePunishmentsByConfig: boolean;
}

export interface Dashboard {
  openCases: number;
  byPriority: Record<Priority, number>;
  unassigned: number;
  mine: number;
  securityBans: number;
  /** In the last 24 hours */
  reportsToday: number;
  flagsLastHour: number;
  playersOnline: number;
  serversConnected: number;
  serversTotal: number;
  emergency: Emergency | null;
  pendingAccess: number | null;
  topCases: CaseRow[];
}

export interface SearchResult {
  cases: CaseRow[];
  players: PlayerRow[];
  punishments: PunishmentRow[];
}

export interface InboxItem {
  id: number;
  kind: string;
  caseId: number | null;
  actor: string | null;
  actorName: string | null;
  text: string;
  link: string;
  createdAt: Instant;
  read: boolean;
}

export interface InboxPage {
  items: InboxItem[];
  unread: number;
  next: number | null;
}

export interface FollowedCase {
  caseId: number;
  player: string;
  status: CaseStatus;
  since: Instant;
}

// Detection -----------------------------------------------------------------------------------------------------

export type CheckVerdict = "COLLECTING" | "READY" | "GOOD" | "TOO_MANY_FALSE_ALARMS";

export interface CheckStats {
  source: string;
  check: string;
  silent: boolean;
  flags: number;
  players: number;
  lastAt: Instant | null;
  justified: number;
  unjustified: number;
  unclear: number;
  otherReasons: number;
  unreviewed: number;
  falseAlarmRate: number | null;
  verdict: CheckVerdict;
  minDecided: number;
  maxFalseAlarmRate: number;
}

export interface UnreviewedPlayer {
  player: Person;
  flags: number;
  firstAt: Instant;
  lastAt: Instant;
  online: boolean;
}

export type Trigger = "chat" | "private" | "sign" | "book" | "command" | "join" | "flag" | "report" | "kill" | "death"
  | "gamemode" | "teleport" | "punished" | "lifted";

export type ConditionType = "all" | "any" | "words" | "contains" | "pattern" | "links" | "caps" | "repeat" | "flood"
  | "length" | "count" | "time" | "playtime" | "first_seen" | "punishments" | "reports" | "banned_alt" | "staff"
  | "permission" | "server" | "world" | "gamemode" | "detail";

export interface Condition {
  type: ConditionType;
  not?: boolean;
  of?: Condition[];
  values?: string[];
  text?: string;
  count?: number;
  seconds?: number;
  minutes?: number;
  percent?: number;
  hours?: number;
  days?: number;
  below?: boolean;
  from?: string;
  to?: string;
  sameDetail?: boolean;
}

export type ActionType = "warn" | "censor" | "block" | "shadow" | "message" | "slow" | "notify" | "open_case"
  | "punish" | "command" | "reset_count" | "stop" | "kick" | "mute" | "record";

export interface RuleAction {
  type: ActionType;
  text?: string;
  reasonId?: number | null;
  seconds?: number;
  minutes?: number;
}

/** Either `if` with its branches, or `do`. */
export interface Block {
  if?: Condition;
  then?: Block[];
  else?: Block[];
  do?: RuleAction;
}

export interface Rule {
  id: number;
  name: string;
  triggers: Trigger[];
  blocks: Block[];
  enabled: boolean;
  testMode: boolean;
}

export interface WordList {
  id: number;
  kind: "BUILTIN" | "URL" | "UPLOAD" | "OWN";
  name: string;
  language: string | null;
  url: string | null;
  enabled: boolean;
  size: number;
  words: string[] | null;
  fetchedAt: Instant | null;
  error: string | null;
}

export interface Panoptes {
  rules: Rule[];
  lists: WordList[];
  mayManage: boolean;
  mayCommand: boolean;
}

export interface RuleHit {
  id: number;
  at: Instant;
  player: Person;
  server: string | null;
  ruleId: number | null;
  rule: string;
  trigger: Trigger;
  text: string | null;
  detail: string | null;
  testMode: boolean;
  actions: RuleAction[];
  caseId: number | null;
}

export interface RuleHits {
  hits: RuleHit[];
  next: number | null;
}

// Response ------------------------------------------------------------------------------------------------------

export type Weekday = "MONDAY" | "TUESDAY" | "WEDNESDAY" | "THURSDAY" | "FRIDAY" | "SATURDAY" | "SUNDAY";

export interface BanWaves {
  settings: { enabled: boolean; days: Weekday[]; from: string; to: string; zone: string; nextAt: Instant | null };
  queue: {
    caseId: number;
    player: Person;
    decidedBy: Person;
    decidedAt: Instant;
    reasons: string[];
    ipBan: boolean;
    failure: string | null;
  }[];
  recent: {
    at: Instant;
    by: Person | null;
    trigger: "schedule" | "manual" | "switched_off" | null;
    issued: number;
    failed: number;
  }[];
}

export interface Webhook {
  id: number;
  name: string;
  urlHint: string;
  events: string[];
  enabled: boolean;
  createdAt: Instant;
  lastSentAt: Instant | null;
  lastError: string | null;
}

export interface Notifications {
  webhooks: Webhook[];
  events: { key: string; label: string; description: string }[];
}

// Administration ------------------------------------------------------------------------------------------------

export type AccountStatus = "PENDING" | "ACTIVE" | "LOCKED";

export interface StaffRow extends Person {
  role: { id: number; name: string; rank: number; owner: boolean } | null;
  account: {
    status: AccountStatus;
    statusReason: string | null;
    createdAt: Instant;
    approvedAt: Instant | null;
    lastLoginAt: Instant | null;
  } | null;
  online: boolean;
  request: {
    roleId: number;
    role: string;
    status: "PENDING" | "DECLINED";
    server: string | null;
    requestedAt: Instant;
  } | null;
  confirmed: boolean;
}

export interface Role {
  id: number;
  name: string;
  rank: number;
  owner: boolean;
  permissions: Permission[];
  members: number;
  node: string | null;
  secondApproval: boolean;
  rules: RoleRules;
}

export type RoleSource = "CONSOLE" | "NODES";

export interface Roles {
  roles: Role[];
  permissions: { key: Permission; group: string; description: string; assignable: boolean }[];
  source: RoleSource;
  gameCheck: boolean;
  nodePrefix: string;
  probe: string;
}

export interface SourcePreview {
  to: RoleSource;
  offlineStaff: number;
  onlineStaff: number;
  pendingRequests: number;
}

export interface Server {
  name: string;
  role: "AGENT" | "GATEWAY";
  platform: string | null;
  platformVersion: string | null;
  pluginVersion: string | null;
  protocolVersion: number | null;
  inGamePunishments: boolean;
  createdAt: Instant;
  lastSeen: Instant | null;
  revokedAt: Instant | null;
  connected: boolean;
}

export interface AuditEntry {
  id: number;
  at: Instant;
  actor: Person | null;
  action: string;
  target: Person | null;
  details: Record<string, unknown> | null;
}

export interface AuditPage {
  entries: AuditEntry[];
  next: number | null;
}

export interface SystemStatus {
  at: Instant;
  core: {
    version: string;
    startedAt: Instant;
    java: string;
    memoryUsed: number;
    memoryMax: number;
    cpuLoad: number | null;
    processors: number;
    threads: number;
    appeals: boolean;
    publicUrl: string;
    geoIp: { downloads: boolean; databases: { type: string; builtAt: Instant }[]; error: string | null };
  };
  database: {
    reachable: boolean;
    latencyMillis: number;
    version: string | null;
    sizeBytes: number | null;
    migration: string | null;
    pool: { active: number; idle: number; total: number; waiting: number } | null;
  };
  servers: {
    id: number;
    name: string;
    role: "AGENT" | "GATEWAY";
    connected: boolean;
    connectedSince: Instant | null;
    lastSeen: Instant | null;
    lastEventAt: Instant | null;
    platform: string | null;
    platformVersion: string | null;
    pluginVersion: string | null;
    eventsPerMinute: number[];
  }[];
  eventsPerMinute: number[];
  notices: { level: "warning" | "error"; text: string }[];
  problems: { at: Instant; level: string; source: string; message: string }[];
}

// Own account ---------------------------------------------------------------------------------------------------

export interface Account extends Person {
  role: string;
  backupCodesLeft: number;
  stepUpUntil: Instant | null;
  sessions: {
    id: string;
    createdAt: Instant;
    lastSeenAt: Instant;
    expiresAt: Instant;
    userAgent: string | null;
    current: boolean;
  }[];
}

export interface Passkey {
  id: number;
  name: string;
  createdAt: Instant;
  lastUsedAt: Instant | null;
}

export interface Appearance {
  theme: string;
  accent: string;
  highContrast: boolean;
  compact: boolean;
  reduceMotion: boolean;
}
