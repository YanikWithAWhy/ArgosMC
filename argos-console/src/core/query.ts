import { QueryCache, QueryClient, keepPreviousData, useMutation, useQuery, useQueryClient, type UseQueryResult } from "@tanstack/react-query";
import { notify } from "../kit/toast";
import { isCoreError, read } from "./http";

/** Someone closed a dialog that asked for something; nothing went wrong. */
export class Cancelled extends Error {}

export const ME = ["me"];

export const queries: QueryClient = new QueryClient({
  queryCache: new QueryCache({
    // The login ended elsewhere: the frame shows the login page as soon as nobody is signed in.
    onError: (error) => {
      if (isCoreError(error, "unauthenticated")) {
        forget();
      }
      portalClosed(error);
    },
  }),
  defaultOptions: {
    queries: {
      staleTime: 5_000,
      retry: (count, error) => count < 2 && isCoreError(error, "unreachable", "internal"),
    },
  },
});

/**
 * Nobody is signed in any more. Everything loaded belongs to the person who was, so the next one never sees any of it.
 * The entry for who is signed in itself has to stay: the frame listens to it.
 */
export function forget(): void {
  queries.setQueryData(ME, null);
  queries.removeQueries({ predicate: ({ queryKey }) => queryKey[0] !== ME[0] });
}

/** The onboarding asks for its code again, or is over, as soon as the Core says so. @return whether it did */
export function portalClosed(error: unknown): boolean {
  if (!isCoreError(error, "onboarding_ended")) {
    return false;
  }
  void queries.invalidateQueries({ queryKey: keyOf("/onboarding"), exact: true });
  return true;
}

/** "/cases/12?x=1" becomes ["cases", "12", "?x=1"], so refreshing "/cases" also refreshes everything below it. */
export function keyOf(path: string): string[] {
  const [place = "", query] = path.split("?");
  const parts = place.split("/").filter(Boolean);
  return query ? [...parts, `?${query}`] : parts;
}

interface Options {
  /** Ask again every so many seconds while the page is visible. */
  every?: number;
  enabled?: boolean;
  /** Keep showing the previous answer while another page or filter loads. */
  keep?: boolean;
  /** Seconds until an answer counts as old. */
  fresh?: number;
}

export function useCore<T>(path: string, { every, enabled, keep, fresh }: Options = {}): UseQueryResult<T> {
  return useQuery<T>({
    queryKey: keyOf(path),
    queryFn: () => read<T>(path),
    enabled,
    refetchInterval: every ? every * 1000 : false,
    placeholderData: keep ? keepPreviousData : undefined,
    ...(fresh === undefined ? {} : { staleTime: fresh * 1000 }),
  });
}

export function useRefresh() {
  const client = useQueryClient();
  return (...paths: string[]) => {
    for (const path of paths) {
      void client.invalidateQueries({ queryKey: keyOf(path) });
    }
  };
}

interface ActionOptions<In, Out> {
  /** What to say when it worked. */
  done?: string | ((result: Out, input: In) => string | null);
  /** Paths whose answers changed. */
  refresh?: string[];
  then?: (result: Out, input: In) => void;
  /** Return true when the error is shown somewhere better than in a message at the edge. */
  failed?: (error: unknown) => boolean;
}

/** Something a person does: runs it, says how it went and refreshes what changed. */
export function useAction<In = void, Out = unknown>(run: (input: In) => Promise<Out>, options: ActionOptions<In, Out> = {}) {
  const refresh = useRefresh();
  return useMutation<Out, Error, In>({
    mutationFn: run,
    onSuccess: (result, input) => {
      refresh(...(options.refresh ?? []));
      const text = typeof options.done === "function" ? options.done(result, input) : options.done;
      if (text) {
        notify.done(text);
      }
      options.then?.(result, input);
    },
    onError: (error) => {
      if (error instanceof Cancelled) {
        return;
      }
      if (isCoreError(error, "unauthenticated")) {
        forget();
      } else if (!options.failed?.(error)) {
        notify.failed(error);
      }
    },
  });
}
