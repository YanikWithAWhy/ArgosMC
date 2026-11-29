import { MutationCache, QueryCache, QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { RouterProvider } from "react-router/dom";
import { isApiError } from "./api/client";
import "./app.css";
import { reloadForUpdate } from "./lib/lazyPage";
import { applyAppearance, storedAppearance, watchSystemTheme } from "./lib/theme";
import { router } from "./router";
import { ME_KEY } from "./session/session";

applyAppearance(storedAppearance());
watchSystemTheme();

// After an update of the Core, a Console that stayed open asks for parts of the old build, which are gone: load the
// new one. Only once in half a minute, so a part that is missing for another reason shows its error instead of
// reloading forever; without session storage there is no such guard, so no reload either.
const RELOADED_AT = "argos.reloadedForUpdate";
window.addEventListener("vite:preloadError", (event) => {
  try {
    if (Date.now() - Number(sessionStorage.getItem(RELOADED_AT) ?? 0) < 30_000) {
      return;
    }
    sessionStorage.setItem(RELOADED_AT, String(Date.now()));
  } catch {
    return;
  }
  event.preventDefault();
  window.location.reload();
});

// A 401 anywhere means the login ended; forgetting who is logged in shows the login page.
function onError(error: unknown) {
  if (isApiError(error) && error.status === 401) {
    queryClient.setQueryData(ME_KEY, null);
  }
}

const queryClient: QueryClient = new QueryClient({
  queryCache: new QueryCache({ onError }),
  mutationCache: new MutationCache({ onError }),
  defaultOptions: {
    queries: {
      staleTime: 15_000,
      retry: (count, error) => !isApiError(error) || (error.status >= 500 && count < 2),
    },
  },
});

// The files a page needs besides its own are fetched ahead; after an update they may be gone too.
window.addEventListener("vite:preloadError", (event) => {
  if (reloadForUpdate()) {
    event.preventDefault();
  }
});

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
