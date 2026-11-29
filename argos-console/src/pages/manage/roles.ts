import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { get } from "../../api/client";
import type { Roles } from "../../api/types";
import { useStepUp } from "../../session/stepUp";

export const ROLES_KEY = ["roles"] as const;
export const STAFF_KEY = ["staff"] as const;

/** All roles, most senior first, with the permissions there are. Only Managers may load them. */
export function useRoles(enabled: boolean) {
  return useQuery({ queryKey: ROLES_KEY, queryFn: () => get<Roles>("/roles"), enabled });
}

/** A change to the roles, and what it does in words for the code dialog. */
export interface RoleChange {
  action: (code?: string) => Promise<Roles>;
  what: string;
}

/** Saves a change with its own code and shows the roles the Core sends back. */
export function useRoleChange() {
  const client = useQueryClient();
  const guarded = useStepUp();
  return useMutation({
    mutationFn: ({ action, what }: RoleChange) => guarded(action, what),
    onSuccess: (roles) => {
      client.setQueryData(ROLES_KEY, roles);
      void client.invalidateQueries({ queryKey: STAFF_KEY });
    },
  });
}
