import { useQuery, useQueryClient } from "@tanstack/react-query";
import { createContext, use, type ReactNode } from "react";
import { get, isApiError } from "../api/client";
import type { Me, Permission } from "../api/types";

interface SessionValue {
  me: Me;
  /** Whether the user's role allows this; Managers may do everything. */
  can: (permission: Permission) => boolean;
  refresh: () => Promise<void>;
}

const SessionContext = createContext<SessionValue | null>(null);

export const ME_KEY = ["me"] as const;

/** Loads who is logged in. {@code null} data means logged out; any page then shows the login. */
export function useMeQuery() {
  return useQuery({
    queryKey: ME_KEY,
    queryFn: async () => {
      try {
        return await get<Me>("/me");
      } catch (error) {
        if (isApiError(error) && error.status === 401) {
          return null;
        }
        throw error;
      }
    },
    staleTime: 60_000,
  });
}

export function SessionProvider({ me, children }: { me: Me; children: ReactNode }) {
  const client = useQueryClient();
  const value: SessionValue = {
    me,
    can: (permission) => me.owner || me.permissions.includes(permission),
    refresh: () => client.invalidateQueries({ queryKey: ME_KEY }),
  };
  return <SessionContext value={value}>{children}</SessionContext>;
}

export function useSession(): SessionValue {
  const session = use(SessionContext);
  if (session === null) {
    throw new Error("useSession outside of a SessionProvider");
  }
  return session;
}
