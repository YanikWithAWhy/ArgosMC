import { CSPProvider } from "@base-ui/react/csp-provider";
import { Tooltip } from "@base-ui/react/tooltip";
import { QueryClientProvider } from "@tanstack/react-query";
import { useEffect } from "react";
import { Navigate, Outlet, RouterProvider, createBrowserRouter, useLocation } from "react-router";
import { useAppearance, wear } from "./core/appearance";
import type { Appearance, Portal } from "./core/contract";
import { ProofHost } from "./core/proof";
import { queries, useCore } from "./core/query";
import { SessionProvider, useMe } from "./core/session";
import { Login } from "./features/access/login";
import { AskHost } from "./kit/ask";
import { MotionRoot } from "./kit/motion";
import { Failure, Waiting } from "./kit/state";
import { Toasts } from "./kit/toast";
import { Frame } from "./shell/frame";
import { Broken, Missing } from "./shell/lost";

/** Shows the Console to whoever is signed in and the login page to everyone else, at the same address. */
function Gate() {
  const me = useMe();
  if (me.isPending) {
    return <div className="alone"><Waiting lines={3} label="Loading the Console" /></div>;
  }
  if (me.data === undefined) {
    return <div className="alone"><Failure error={me.error} retry={() => void me.refetch()} /></div>;
  }
  if (me.data === null) {
    return <Entrance />;
  }
  return (
    <SessionProvider me={me.data}>
      <ProofHost>
        <AskHost>
          <OwnAppearance />
          <Frame />
        </AskHost>
      </ProofHost>
    </SessionProvider>
  );
}

/** The login page, or the setup as long as there is nobody who could sign in. */
function Entrance() {
  const portal = useCore<Portal>("/onboarding");
  if (portal.isPending) {
    return <div className="alone"><Waiting lines={3} label="Loading the Console" /></div>;
  }
  return portal.data?.open && portal.data.first ? <Navigate to="/onboarding" replace /> : <Login setup={portal.data?.open ?? false} />;
}

/** Puts on the look that is saved for this account, whatever this browser remembered. */
function OwnAppearance() {
  const { data } = useCore<Appearance>("/account/appearance", { fresh: 300 });
  useEffect(() => {
    if (data) {
      wear(data);
    }
  }, [data]);
  return null;
}

/** Old addresses people may have kept. */
function Moved({ to }: { to: string }) {
  const { search } = useLocation();
  return <Navigate to={to + search} replace />;
}

const router = createBrowserRouter([
  {
    element: <Outlet />,
    errorElement: <Broken />,
    hydrateFallbackElement: <div className="alone"><Waiting lines={3} label="Loading the Console" /></div>,
    children: [
      { path: "/onboarding", lazy: async () => ({ Component: (await import("./features/onboarding/portal")).Onboarding }) },
      { path: "/setup", lazy: async () => ({ Component: (await import("./features/access/setup")).Setup }) },
      { path: "/appeal", lazy: async () => ({ Component: (await import("./features/access/appeal")).PublicAppeal }) },
      {
        element: <Gate />,
        children: [{
          errorElement: <Broken />,
          children: [
            { path: "/", lazy: async () => ({ Component: (await import("./features/overview")).Overview }) },
            { path: "/cases", lazy: async () => ({ Component: (await import("./features/cases/queue")).Queue }) },
            { path: "/cases/:id", lazy: async () => ({ Component: (await import("./features/cases/case")).Case }) },
            { path: "/players", lazy: async () => ({ Component: (await import("./features/players/search")).Players }) },
            { path: "/players/:id", lazy: async () => ({ Component: (await import("./features/players/player")).Player }) },
            { path: "/punishments", lazy: async () => ({ Component: (await import("./features/punishments")).Punishments }) },
            { path: "/appeals", lazy: async () => ({ Component: (await import("./features/appeals")).AppealsPage }) },
            { path: "/manage/audit", lazy: async () => ({ Component: (await import("./features/audit")).Audit }) },
            { path: "/manage/checks", lazy: async () => ({ Component: (await import("./features/checks")).Checks }) },
            { path: "/manage/panoptes", lazy: async () => ({ Component: (await import("./features/panoptes/rules")).PanoptesPage }) },
            { path: "/manage/panoptes/rules/:id", lazy: async () => ({ Component: (await import("./features/panoptes/editor")).RulePage }) },
            { path: "/manage/waves", lazy: async () => ({ Component: (await import("./features/waves")).Waves }) },
            { path: "/manage/emergency", lazy: async () => ({ Component: (await import("./features/emergency")).EmergencyPage }) },
            { path: "/manage/notifications", lazy: async () => ({ Component: (await import("./features/discord")).Discord }) },
            { path: "/manage/catalog", lazy: async () => ({ Component: (await import("./features/catalog")).Catalog }) },
            { path: "/manage/staff", lazy: async () => ({ Component: (await import("./features/team")).Team }) },
            { path: "/manage/roles", lazy: async () => ({ Component: (await import("./features/roles/roles")).RolesPage }) },
            { path: "/manage/roles/:id", lazy: async () => ({ Component: (await import("./features/roles/role")).RolePage }) },
            { path: "/manage/servers", lazy: async () => ({ Component: (await import("./features/servers")).Servers }) },
            { path: "/manage/status", lazy: async () => ({ Component: (await import("./features/status")).Status }) },
            { path: "/account", lazy: async () => ({ Component: (await import("./features/account/account")).AccountPage }) },
            { path: "/account/appearance", lazy: async () => ({ Component: (await import("./features/account/appearance")).AppearancePage }) },
            { path: "/account/news", lazy: async () => ({ Component: (await import("./features/account/news")).News }) },
            { path: "/appearance", element: <Moved to="/account/appearance" /> },
            { path: "/news", element: <Moved to="/account/news" /> },
            { path: "*", element: <Missing /> },
          ],
        }],
      },
    ],
  },
]);

export function App() {
  const { reduceMotion } = useAppearance();
  return (
    // The Core's security policy allows no <style> elements; style/kit.css has what the components would add.
    <CSPProvider disableStyleElements>
      <QueryClientProvider client={queries}>
        <MotionRoot still={reduceMotion}>
          <Tooltip.Provider delay={350}>
            <Toasts>
              <RouterProvider router={router} />
            </Toasts>
          </Tooltip.Provider>
        </MotionRoot>
      </QueryClientProvider>
    </CSPProvider>
  );
}
