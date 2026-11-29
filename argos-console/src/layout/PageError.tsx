import { useRouteError } from "react-router";
import { Button } from "../ui/Button";

/**
 * In place of a page that failed: what likely happened and a way out, instead of the router's bare error screen. A page
 * whose file is missing after an update has already reloaded once by itself, see lib/lazyPage.
 */
export function PageError() {
  const error = useRouteError();
  const message = error instanceof Error ? error.message : String(error);
  const missing = /dynamically imported module|importing a module script failed|error loading dynamically/i.test(message);
  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-3 px-4 py-12">
      <h1>{missing ? "This page could not load" : "Something went wrong"}</h1>
      <p className="text-ink-2">
        {missing
          ? "The Console may have been updated, or the Core is not reachable right now. Reloading fetches the current version."
          : "The page ran into an error. Reloading usually helps; if it does not, the details below help whoever looks into it."}
      </p>
      <div>
        <Button variant="primary" onClick={() => window.location.reload()}>Reload</Button>
      </div>
      {missing ? null : (
        <pre className="overflow-x-auto rounded-md bg-surface-2 p-3 text-[0.8125rem] text-ink-2">{message}</pre>
      )}
    </div>
  );
}
