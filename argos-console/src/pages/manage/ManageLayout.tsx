import { NavLink, Outlet } from "react-router";
import type { Permission } from "../../api/types";
import { useSession } from "../../session/session";

/** Pages with a permission are hidden from everyone without it. */
const PAGES: { to: string; label: string; permission?: Permission; also?: Permission; hint: string }[] = [
  { to: "/manage/catalog", label: "Punishment catalogue", hint: "Reasons and their durations" },
  { to: "/manage/emergency", label: "Emergency mode", hint: "/punish in game" },
  { to: "/manage/waves", label: "Ban waves", permission: "waves.manage", hint: "Verdicts carried out together" },
  { to: "/manage/checks", label: "Anticheat checks", permission: "flags.view", hint: "False alarms per check" },
  // Whoever manages Panoptes reads it too.
  { to: "/manage/panoptes", label: "Panoptes (Automation)", permission: "panoptes.view", also: "panoptes.manage",
    hint: "Rules that watch and act" },
  { to: "/manage/audit", label: "Audit log", permission: "audit.view", hint: "All staff actions" },
  { to: "/manage/staff", label: "Staff and access", permission: "staff.manage", hint: "Staff accounts and roles" },
  { to: "/manage/roles", label: "Roles", permission: "staff.manage", hint: "Permissions per role" },
  { to: "/manage/servers", label: "Servers", permission: "servers.manage", hint: "Connections and tokens" },
  { to: "/manage/status", label: "Status", permission: "status.view", hint: "Servers, load and problems" },
  { to: "/manage/notifications", label: "Notifications", permission: "notifications.manage", hint: "Discord webhooks" },
];

export default function ManageLayout() {
  const { can } = useSession();
  return (
    <div className="mx-auto grid w-full max-w-6xl gap-x-10 gap-y-6 px-4 pb-16 pt-6 md:grid-cols-[14rem_minmax(0,1fr)]">
      <nav aria-label="Manage" className="flex flex-col gap-0.5">
        <h1 className="mb-3">Manage</h1>
        {PAGES.filter((page) => !page.permission || can(page.permission) || (page.also && can(page.also))).map((page) => (
          <NavLink key={page.to} to={page.to}
            className={({ isActive }) => `flex flex-col rounded-md px-3 py-2 no-underline ${isActive
              ? "bg-teal-soft text-teal" : "hover:bg-surface-2"}`}>
            <span className="font-medium">{page.label}</span>
            <span className="text-xs text-ink-3">{page.hint}</span>
          </NavLink>
        ))}
      </nav>
      <div className="min-w-0">
        <Outlet />
      </div>
    </div>
  );
}
