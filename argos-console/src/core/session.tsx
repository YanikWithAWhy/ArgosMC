import { useQuery } from "@tanstack/react-query";
import { createContext, use, useMemo, type ReactNode } from "react";
import type { Me, Permission } from "./contract";
import { isCoreError, read, send } from "./http";
import { ME, forget } from "./query";

interface Session {
  me: Me;
  may: (permission: Permission) => boolean;
}

const SessionContext = createContext<Session | null>(null);

/** Who is signed in: undefined while asking, null when nobody is. */
export const useMe = () => useQuery<Me | null>({
  queryKey: ME,
  queryFn: async () => {
    try {
      return await read<Me>("/me");
    } catch (error) {
      if (isCoreError(error, "unauthenticated", "account_locked", "account_pending")) {
        return null;
      }
      throw error;
    }
  },
  // A role that changed, or a login that ran out, shows within a minute.
  refetchInterval: (query) => (query.state.data ? 60_000 : false),
  staleTime: 30_000,
});

export function SessionProvider({ me, children }: { me: Me; children: ReactNode }) {
  const session = useMemo<Session>(() => {
    const granted = new Set(me.permissions);
    return { me, may: (permission) => granted.has(permission) };
  }, [me]);
  return <SessionContext value={session}>{children}</SessionContext>;
}

export function useSession(): Session {
  const session = use(SessionContext);
  if (!session) {
    throw new Error("Used outside of a login");
  }
  return session;
}

export async function signOut(): Promise<void> {
  try {
    await send("/auth/logout");
  } finally {
    forget();
  }
}
