import { MutationCache, QueryCache, QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { RouterProvider } from "react-router/dom";
import { isApiError } from "./api/client";
import "./app.css";
import { applyAppearance, storedAppearance, watchSystemTheme } from "./lib/theme";
import { router } from "./router";
import { ME_KEY } from "./session/session";

applyAppearance(storedAppearance());
watchSystemTheme();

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

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
