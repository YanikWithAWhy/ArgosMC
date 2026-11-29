import { lazy, Suspense, type ReactNode } from "react";
import { createBrowserRouter, Navigate } from "react-router";
import { AuthGate } from "./layout/AuthGate";
import { NotFound } from "./layout/NotFound";
import { Shell } from "./layout/Shell";
import { CasePage } from "./pages/cases/CasePage";
import { OverviewPage } from "./pages/OverviewPage";
import { PlayerPage } from "./pages/players/PlayerPage";
import { PlayersPage } from "./pages/players/PlayersPage";
import { AppealsPage } from "./pages/AppealsPage";
import { PunishmentsPage } from "./pages/PunishmentsPage";
import { Loading } from "./ui/bits";

// Pages most staff rarely open load on demand, which keeps the queue quick to start.
const SetupPage = lazy(() => import("./pages/SetupPage"));
const AppealPage = lazy(() => import("./pages/AppealPage"));
const AccountPage = lazy(() => import("./pages/AccountPage"));
const ManageLayout = lazy(() => import("./pages/manage/ManageLayout"));
const CatalogPage = lazy(() => import("./pages/manage/CatalogPage"));
const StaffPage = lazy(() => import("./pages/manage/StaffPage"));
const RolesPage = lazy(() => import("./pages/manage/RolesPage"));
const RoleEditorPage = lazy(() => import("./pages/manage/RoleEditor"));
const ServersPage = lazy(() => import("./pages/manage/ServersPage"));
const AuditPage = lazy(() => import("./pages/manage/AuditPage"));
const EmergencyPage = lazy(() => import("./pages/manage/EmergencyPage"));
const ChecksPage = lazy(() => import("./pages/manage/ChecksPage"));
const PanoptesPage = lazy(() => import("./pages/manage/PanoptesPage"));
const StatusPage = lazy(() => import("./pages/manage/StatusPage"));
const NotificationsPage = lazy(() => import("./pages/manage/NotificationsPage"));
const BanWavesPage = lazy(() => import("./pages/manage/BanWavesPage"));
const RuleEditorPage = lazy(() => import("./pages/manage/panoptes/RuleEditor"));

const later = (page: ReactNode) => <Suspense fallback={<div className="p-6"><Loading /></div>}>{page}</Suspense>;

export const router = createBrowserRouter([
  // Blank while it loads: the setup opens with the animated welcome, nothing should flash before it.
  { path: "/setup", element: <Suspense fallback={<div className="min-h-dvh" />}><SetupPage /></Suspense> },
  // For banned players: no login, no Console around it.
  { path: "/appeal", element: <Suspense fallback={<div className="min-h-dvh" />}><AppealPage /></Suspense> },
  {
    path: "/",
    element: <AuthGate><Shell /></AuthGate>,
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
]);
