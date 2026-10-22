import { useQuery } from "@tanstack/react-query";
import { get } from "../../api/client";
import type { Roles } from "../../api/types";

export const ROLES_KEY = ["roles"] as const;
export const STAFF_KEY = ["staff"] as const;

/** All roles, most senior first, with the permissions there are. Only Managers may load them. */
export function useRoles(enabled: boolean) {
  return useQuery({ queryKey: ROLES_KEY, queryFn: () => get<Roles>("/roles"), enabled });
}
