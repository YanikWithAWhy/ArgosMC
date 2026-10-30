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
  dashboard: ["dashboard"] as const,
  cases: ["cases"] as const,
  caseList: (view: QueueView, q: string, priority: Priority | "", page: number) =>
    ["cases", "list", view, q, priority, page] as const,
  case: (id: number) => ["cases", "detail", id] as const,
  players: ["players"] as const,
  player: (id: string) => ["players", "profile", id] as const,
  timeline: (id: string, kinds: string) => ["players", "timeline", id, kinds] as const,
  sessions: (id: string) => ["players", "sessions", id] as const,
  sessionEntries: (id: string, from: string, to: string | null) => ["players", "session", id, from, to] as const,
  staffActivity: (id: string) => ["players", "staff-activity", id] as const,
  playerPunishments: (id: string) => ["players", "punishments", id] as const,
  playerCases: (id: string) => ["players", "cases", id] as const,
  punishments: ["punishments"] as const,
  catalog: ["catalog"] as const,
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

export function useTimeline(id: string, kinds: TimelineKind[]) {
  const kindList = kinds.join(",");
  return useInfiniteQuery({
    queryKey: keys.timeline(id, kindList),
    queryFn: ({ pageParam }) => get<Timeline>(`/players/${id}/timeline${query({ before: pageParam, kinds: kindList })}`),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
  });
}

export function useSessions(id: string) {
  return useInfiniteQuery({
    queryKey: keys.sessions(id),
    queryFn: ({ pageParam }) => get<Sessions>(`/players/${id}/sessions${query({ before: pageParam })}`),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
  });
}

/** Everything within one session, newest first. */
export function useSessionEntries(id: string, from: string, to: string | null, enabled: boolean) {
  return useQuery({
    queryKey: keys.sessionEntries(id, from, to),
    // A moment after the end, so the logout itself is still inside.
    queryFn: () => get<Timeline>(`/players/${id}/timeline${query({
      after: from,
      before: to ? new Date(new Date(to).getTime() + 1000).toISOString() : null,
      kinds: SESSION_KINDS.join(","),
    })}`),
    enabled,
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

export function useCatalog() {
  return useQuery({ queryKey: keys.catalog, queryFn: () => get<CatalogReason[]>("/catalog"), staleTime: 300_000 });
}
