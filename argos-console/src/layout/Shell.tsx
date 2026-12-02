import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Bell, CircleUser, LogOut, Palette, Siren } from "lucide-react";
import { Fragment, useEffect, useRef } from "react";
import { Link, NavLink, Outlet, useLocation, useNavigate } from "react-router";
import { get, post } from "../api/client";
import type { EmergencyState } from "../api/types";
import { formatDateTime } from "../lib/format";
import { useAppearance } from "../lib/useAppearance";
import { useHeightVar } from "../lib/useHeightVar";
import { applyAppearance } from "../lib/theme";
import { ME_KEY, useSession } from "../session/session";
import { GlobalSearch } from "../ui/GlobalSearch";
import { InboxBell } from "./InboxBell";
import { ArgosMark } from "./ArgosMark";

const NAV = [
  { to: "/", label: "Overview", end: true },
  { to: "/players", label: "Players", end: false },
  { to: "/punishments", label: "Punishments", end: false },
  { to: "/manage", label: "Manage", end: false },
];

export function Shell() {
  const appearance = useAppearance();
  // The account's choice wins over what this browser used last.
  useEffect(() => {
    if (appearance.data) {
      applyAppearance(appearance.data);
    }
  }, [appearance.data]);
  return (
    <div className="flex min-h-dvh flex-col">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:left-3 focus:top-3 focus:z-50
        focus:rounded focus:bg-surface focus:px-3 focus:py-2">
        Skip to content
      </a>
      <TopBar />
      <EmergencyBand />
      <main id="main" className="flex min-h-0 flex-1 flex-col">
        <Outlet />
      </main>
    </div>
  );
}

function TopBar() {
  // The overview has the big search box; elsewhere a small one sits up here.
  const onOverview = useLocation().pathname === "/";
  const header = useRef<HTMLElement>(null);
  useHeightVar(header, "--top-bar-height");
  return (
    <header ref={header} className="sticky top-0 z-30 border-b border-line bg-surface/95 backdrop-blur">
      <div className="mx-auto flex max-w-[1680px] flex-wrap items-center gap-x-6 gap-y-1 px-4 py-2 lg:flex-nowrap">
        <Link to="/" className="flex items-center gap-2 rounded py-1 no-underline" aria-label="Argos Console, overview">
          <ArgosMark className="size-7" />
          <span translate="no" className="wide text-[1.0625rem] font-semibold tracking-tight">Argos</span>
        </Link>
        <nav aria-label="Main" className="order-last -mx-1 flex w-full gap-1 overflow-x-auto [scrollbar-width:none]
          lg:order-none lg:w-auto [&::-webkit-scrollbar]:hidden">
          {NAV.map((item) => (
            <Fragment key={item.to}>
              {/* Appeals sit next to the punishments they are about. */}
              {item.to === "/manage" ? <AppealsLink /> : null}
              <NavLink to={item.to} end={item.end} className={navClass}>{item.label}</NavLink>
            </Fragment>
          ))}
        </nav>
        <div className="ml-auto flex items-center gap-2">
          {onOverview ? null : <div className="hidden sm:block"><GlobalSearch size="compact" /></div>}
          <InboxBell />
          <UserMenu />
        </div>
      </div>
    </header>
  );
}

const navClass = ({ isActive }: { isActive: boolean }) => `flex items-center gap-1.5 whitespace-nowrap rounded-md
  px-2.5 py-1.5 font-medium no-underline transition-colors ${isActive ? "bg-teal-soft text-teal"
  : "text-ink-2 hover:bg-surface-2 hover:text-ink"}`;

/** Shown while the Core takes appeals, or while some still wait for an answer; with how many are open. */
function AppealsLink() {
  const { can } = useSession();
  const count = useQuery({
    queryKey: ["appeals", "count"],
    queryFn: () => get<{ open: number; enabled: boolean }>("/appeals/count"),
    enabled: can("cases.view"),
    refetchInterval: 60_000,
  });
  if (!count.data || (!count.data.enabled && count.data.open === 0)) {
    return null;
  }
  return (
    <NavLink to="/appeals" className={navClass}>
      Appeals
      {count.data.open > 0 ? (
        <span className="rounded-full bg-teal px-1.5 text-xs font-semibold leading-5 text-on-teal"
          aria-label={`${count.data.open} open`}>{count.data.open}</span>
      ) : null}
    </NavLink>
  );
}

function UserMenu() {
  const { me } = useSession();
  const client = useQueryClient();
  const menu = useRef<HTMLDetailsElement>(null);
  const location = useLocation();
  const navigate = useNavigate();

  // Closes after choosing something, and when clicking anywhere else.
  useEffect(() => {
    menu.current?.removeAttribute("open");
  }, [location]);
  useEffect(() => {
    function onClick(event: MouseEvent) {
      if (menu.current && !menu.current.contains(event.target as Node)) {
        menu.current.removeAttribute("open");
      }
    }
    document.addEventListener("click", onClick);
    return () => document.removeEventListener("click", onClick);
  }, []);

  async function logout() {
    try {
      await post("/auth/logout");
    } finally {
      // Logged out first: the login page replaces the Console at once. Clearing the whole cache before that would
      // detach the page from its login, which then kept showing the Console with "Please log in" everywhere.
      client.setQueryData(ME_KEY, null);
      client.removeQueries({ predicate: (cached) => cached.queryKey[0] !== ME_KEY[0] });
      // Back to the start, so the next login does not land on the last page someone else had open.
      void navigate("/", { replace: true });
    }
  }
  return (
    <details ref={menu} className="relative">
      <summary className="flex list-none items-center gap-2 rounded-md px-2 py-1.5 hover:bg-surface-2
        [&::-webkit-details-marker]:hidden">
        <CircleUser aria-hidden className="size-5 text-ink-2" />
        <span className="hidden flex-col leading-tight md:flex">
          <span className="font-medium">{me.name}</span>
          <span className="text-xs text-ink-3">{me.role}</span>
        </span>
        <span className="sr-only md:hidden">Account menu for {me.name}</span>
      </summary>
      <div className="absolute right-0 top-full z-40 mt-1 flex w-52 flex-col rounded-lg border border-line bg-surface
        p-1 shadow-[0_12px_32px_-16px_rgb(6_25_31/0.4)]">
        <Link to="/account" className="rounded px-3 py-2 no-underline hover:bg-surface-2">Your account</Link>
        <Link to="/appearance" className="flex items-center gap-2 rounded px-3 py-2 no-underline hover:bg-surface-2">
          <Palette aria-hidden className="size-4" /> Appearance
        </Link>
        <Link to="/news" className="flex items-center gap-2 rounded px-3 py-2 no-underline hover:bg-surface-2">
          <Bell aria-hidden className="size-4" /> News
        </Link>
        <button type="button" onClick={logout}
          className="flex items-center gap-2 rounded px-3 py-2 text-left hover:bg-surface-2">
          <LogOut aria-hidden className="size-4" /> Log out
        </button>
      </div>
    </details>
  );
}

function EmergencyBand() {
  const emergency = useQuery({
    queryKey: ["emergency"],
    queryFn: () => get<EmergencyState>("/emergency"),
    refetchInterval: 60_000,
  });
  const state = emergency.data?.emergency;
  if (!state) {
    return null;
  }
  return (
    <div role="status" className="bg-danger text-white dark:text-[#2a0c0a]">
      <div className="mx-auto flex max-w-[1680px] flex-wrap items-center gap-x-3 gap-y-1 px-4 py-2">
        <Siren aria-hidden className="size-4.5 shrink-0" />
        <p className="font-semibold">Emergency mode until {formatDateTime(state.until)}.</p>
        <p>
          Staff can use /punish in game. Switched on by {state.enabledBy.name}: “{state.justification}”
        </p>
        <Link to="/manage/emergency" className="ml-auto underline underline-offset-2">Details</Link>
      </div>
    </div>
  );
}
