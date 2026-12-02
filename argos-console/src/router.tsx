import { Suspense, type ReactNode } from "react";
import { createBrowserRouter, Navigate } from "react-router";
import { AuthGate } from "./layout/AuthGate";
import { NotFound } from "./layout/NotFound";
import { PageError } from "./layout/PageError";
import { Shell } from "./layout/Shell";
import { CasePage } from "./pages/cases/CasePage";
import { OverviewPage } from "./pages/OverviewPage";
import { PlayerPage } from "./pages/players/PlayerPage";
import { PlayersPage } from "./pages/players/PlayersPage";
import { AppealsPage } from "./pages/AppealsPage";
import { PunishmentsPage } from "./pages/PunishmentsPage";
import { lazyPage } from "./lib/lazyPage";
import { Loading } from "./ui/bits";

// Pages most staff rarely open load on demand, which keeps the queue quick to start.
const SetupPage = lazyPage(() => import("./pages/SetupPage"));
const AppealPage = lazyPage(() => import("./pages/AppealPage"));
const AccountPage = lazyPage(() => import("./pages/AccountPage"));
const AppearancePage = lazyPage(() => import("./pages/AppearancePage"));
const NewsSettingsPage = lazyPage(() => import("./pages/NewsSettingsPage"));
const ManageLayout = lazyPage(() => import("./pages/manage/ManageLayout"));
const CatalogPage = lazyPage(() => import("./pages/manage/CatalogPage"));
const StaffPage = lazyPage(() => import("./pages/manage/StaffPage"));
const RolesPage = lazyPage(() => import("./pages/manage/RolesPage"));
const RoleEditorPage = lazyPage(() => import("./pages/manage/RoleEditor"));
const ServersPage = lazyPage(() => import("./pages/manage/ServersPage"));
const AuditPage = lazyPage(() => import("./pages/manage/AuditPage"));
const EmergencyPage = lazyPage(() => import("./pages/manage/EmergencyPage"));
const ChecksPage = lazyPage(() => import("./pages/manage/ChecksPage"));
const PanoptesPage = lazyPage(() => import("./pages/manage/PanoptesPage"));
const StatusPage = lazyPage(() => import("./pages/manage/StatusPage"));
const NotificationsPage = lazyPage(() => import("./pages/manage/NotificationsPage"));
const BanWavesPage = lazyPage(() => import("./pages/manage/BanWavesPage"));
const RuleEditorPage = lazyPage(() => import("./pages/manage/panoptes/RuleEditor"));

const later = (page: ReactNode) => <Suspense fallback={<div className="p-6"><Loading /></div>}>{page}</Suspense>;

export const router = createBrowserRouter([
  // Blank while it loads: the setup opens with the animated welcome, nothing should flash before it.
  { path: "/setup", element: <Suspense fallback={<div className="min-h-dvh" />}><SetupPage /></Suspense>,
    errorElement: <PageError /> },
  // For banned players: no login, no Console around it.
  { path: "/appeal", element: <Suspense fallback={<div className="min-h-dvh" />}><AppealPage /></Suspense>,
    errorElement: <PageError /> },
  {
    path: "/",
    element: <AuthGate><Shell /></AuthGate>,
    children: [
      {
        // A page that fails shows why in its place; the menu around it stays.
        errorElement: <PageError />,
        children: [
          { index: true, element: <OverviewPage /> },
          // The case list lives on the overview; old links to /cases still land there.
          { path: "cases", element: <Navigate to="/" replace /> },
          { path: "cases/:id", element: <CasePage /> },
          { path: "players", element: <PlayersPage /> },
          { path: "players/:id", element: <PlayerPage /> },
          { path: "punishments", element: <PunishmentsPage /> },
          { path: "appeals", element: <AppealsPage /> },
          { path: "account", element: later(<AccountPage />) },
          { path: "appearance", element: later(<AppearancePage />) },
          { path: "news", element: later(<NewsSettingsPage />) },
          {
            path: "manage",
            element: later(<ManageLayout />),
            children: [
              { index: true, element: later(<CatalogPage />) },
              { path: "catalog", element: later(<CatalogPage />) },
              { path: "staff", element: later(<StaffPage />) },
              { path: "roles", element: later(<RolesPage />) },
              { path: "roles/:id", element: later(<RoleEditorPage />) },
              { path: "servers", element: later(<ServersPage />) },
              { path: "audit", element: later(<AuditPage />) },
              { path: "emergency", element: later(<EmergencyPage />) },
              { path: "waves", element: later(<BanWavesPage />) },
              { path: "checks", element: later(<ChecksPage />) },
              { path: "status", element: later(<StatusPage />) },
              { path: "notifications", element: later(<NotificationsPage />) },
              { path: "panoptes", element: later(<PanoptesPage />) },
              { path: "panoptes/rules/:id", element: later(<RuleEditorPage />) },
            ],
          },
          { path: "*", element: <NotFound /> },
        ],
      },
    ],
  },
]);
