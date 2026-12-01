import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { get, query } from "./client";
import type {
  AuditPage,
  CaseDetail,
  CaseRow,
  CatalogReason,
  Dashboard,
  Page,
  PlayerProfile,
  PlayerRow,
  Priority,
  PunishmentRow,
  PunishmentType,
  Sessions,
  Timeline,
  TimelineKind,
} from "./types";

export type QueueView = "open" | "mine" | "unassigned" | "closed" | "all";

export const keys = {
  // Under the cases, so everything that changes a case refreshes the dashboard's figures too.
  dashboard: ["cases", "dashboard"] as const,
  cases: ["cases"] as const,
  caseList: (view: QueueView, q: string, priority: Priority | "", page: number) =>
    ["cases", "list", view, q, priority, page] as const,
  case: (id: number) => ["cases", "detail", id] as const,
  players: ["players"] as const,
  player: (id: string) => ["players", "profile", id] as const,
  timeline: (id: string, kinds: string, window: TimeWindow | null, limit: number | null) =>
    ["players", "timeline", id, kinds, window?.from ?? null, window?.to ?? null, limit] as const,
  sessions: (id: string, until: string | null) => ["players", "sessions", id, until] as const,
  sessionEntries: (id: string, from: string, to: string | null, kinds: string) =>
    ["players", "session", id, from, to, kinds] as const,
  staffActivity: (id: string) => ["players", "staff-activity", id] as const,
  playerPunishments: (id: string) => ["players", "punishments", id] as const,
  playerCases: (id: string) => ["players", "cases", id] as const,
  punishments: ["punishments"] as const,
  catalog: ["catalog"] as const,
  waves: ["waves"] as const,
  waveStatus: ["waves", "status"] as const,
};

export function useDashboard() {
  return useQuery({ queryKey: keys.dashboard, queryFn: () => get<Dashboard>("/dashboard"), refetchInterval: 30_000 });
}

export function useCaseList(view: QueueView, q: string, priority: Priority | "", page: number) {
  return useQuery({
    queryKey: keys.caseList(view, q, priority, page),
    queryFn: () => get<Page<CaseRow>>(`/cases${query({ view, q, priority, page })}`),
    refetchInterval: 20_000,
    placeholderData: (previous) => previous,
  });
}

export function useCase(id: number) {
  return useQuery({ queryKey: keys.case(id), queryFn: () => get<CaseDetail>(`/cases/${id}`), refetchInterval: 30_000 });
}

export function usePlayerSearch(q: string) {
  return useQuery({
    queryKey: [...keys.players, "search", q],
    queryFn: () => get<PlayerRow[]>(`/players${query({ q })}`),
    placeholderData: (previous) => previous,
  });
}

export function usePlayer(id: string) {
  return useQuery({ queryKey: keys.player(id), queryFn: () => get<PlayerProfile>(`/players/${id}`) });
}

export function usePlayerPunishments(id: string) {
  return useQuery({
    queryKey: keys.playerPunishments(id),
    queryFn: () => get<PunishmentRow[]>(`/players/${id}/punishments`),
  });
}

export function usePlayerCases(id: string) {
  return useQuery({ queryKey: keys.playerCases(id), queryFn: () => get<CaseRow[]>(`/players/${id}/cases`) });
}

/** A stretch of time, as ISO instants: from inclusive, to exclusive. */
export interface TimeWindow {
  from: string;
  to: string;
}

/**
 * Newest first; within `window` if one is given, otherwise everything. No kinds means every kind; `limit` is the
 * size of a page (the Core's default if left out, at most 2000).
 */
export function useTimeline(id: string, kinds: TimelineKind[], window: TimeWindow | null = null,
  limit: number | null = null, enabled = true) {
  const kindList = kinds.join(",");
  return useInfiniteQuery({
    enabled,
    queryKey: keys.timeline(id, kindList, window, limit),
    queryFn: ({ pageParam }) => get<Timeline>(`/players/${id}/timeline${query({
      before: pageParam ?? window?.to,
      after: window?.from,
      kinds: kindList,
      limit,
    })}`),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
  });
}

/** Visits newest first; with `until`, only those that began before it. */
export function useSessions(id: string, until: string | null = null) {
  return useInfiniteQuery({
    queryKey: keys.sessions(id, until),
    queryFn: ({ pageParam }) => get<Sessions>(`/players/${id}/sessions${query({ before: pageParam ?? until })}`),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
  });
}

/** Everything within one session, newest first, of the given kinds. */
export function useSessionEntries(id: string, from: string, to: string | null, kinds: TimelineKind[], enabled: boolean) {
  const kindList = kinds.join(",");
  return useQuery({
    queryKey: keys.sessionEntries(id, from, to, kindList),
    // A moment after the end, so the logout itself is still inside.
    queryFn: () => get<Timeline>(`/players/${id}/timeline${query({
      after: from,
      before: to ? new Date(new Date(to).getTime() + 1000).toISOString() : null,
      kinds: kindList,
    })}`),
    enabled: enabled && kinds.length > 0,
  });
}

/** What a session holds; notes, cases and punishments belong to the staff's side, not the player's. */
export const SESSION_KINDS: TimelineKind[] = ["switch", "chat", "filtered", "command", "game", "flag", "report",
  "reported"];

export function useStaffActivity(id: string) {
  return useInfiniteQuery({
    queryKey: keys.staffActivity(id),
    queryFn: ({ pageParam }) => get<AuditPage>(`/players/${id}/staff-activity${query({ before: pageParam })}`),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
  });
}

export function usePunishments(filter: string, type: PunishmentType | "", q: string, page: number) {
  return useQuery({
    queryKey: [...keys.punishments, filter, type, q, page],
    queryFn: () => get<Page<PunishmentRow>>(`/punishments${query({ filter, type, q, page })}`),
    placeholderData: (previous) => previous,
  });
}

/** Whether ban waves are on; anyone signed in may ask. */
export function useWaveStatus() {
  return useQuery({ queryKey: keys.waveStatus, queryFn: () => get<{ enabled: boolean }>("/waves/status"),
    staleTime: 60_000 });
}

export function useCatalog() {
  return useQuery({ queryKey: keys.catalog, queryFn: () => get<CatalogReason[]>("/catalog"), staleTime: 300_000 });
}
