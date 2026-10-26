import { useQuery } from "@tanstack/react-query";
import { get } from "../api/client";
import type { Appearance } from "./theme";

export const APPEARANCE_KEY = ["account", "appearance"] as const;

/** The logged-in staff member's theme and accent colour. */
export function useAppearance() {
  return useQuery({
    queryKey: APPEARANCE_KEY,
    queryFn: () => get<Appearance>("/account/appearance"),
    staleTime: Infinity,
  });
}
