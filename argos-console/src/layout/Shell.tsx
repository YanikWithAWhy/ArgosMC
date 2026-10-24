import { useQuery, useQueryClient } from "@tanstack/react-query";
import { CircleUser, LogOut, Monitor, Moon, Siren, Sun } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Link, NavLink, Outlet, useLocation, useNavigate } from "react-router";
import { get, post } from "../api/client";
import type { EmergencyState } from "../api/types";
import { formatDateTime } from "../lib/format";
import { saveTheme, storedTheme, type ThemeChoice } from "../lib/theme";
import { ME_KEY, useSession } from "../session/session";
import { GlobalSearch } from "../ui/GlobalSearch";
import { ArgosMark } from "./ArgosMark";

const NAV = [
  { to: "/", label: "Overview", end: true },
  { to: "/players", label: "Players", end: false },
  { to: "/punishments", label: "Punishments", end: false },
  { to: "/manage", label: "Manage", end: false },
];

export function Shell() {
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
  return (
    <header className="sticky top-0 z-30 border-b border-line bg-surface/95 backdrop-blur">
      <div className="mx-auto flex max-w-[1680px] flex-wrap items-center gap-x-6 gap-y-1 px-4 py-2 lg:flex-nowrap">
        <Link to="/" className="flex items-center gap-2 rounded py-1 no-underline" aria-label="Argos Console, overview">
          <ArgosMark className="size-7" />
          <span translate="no" className="wide text-[1.0625rem] font-semibold tracking-tight">Argos</span>
        </Link>
        <nav aria-label="Main" className="order-last -mx-1 flex w-full gap-1 overflow-x-auto [scrollbar-width:none]
          lg:order-none lg:w-auto [&::-webkit-scrollbar]:hidden">
          {NAV.map((item) => (
            <NavLink key={item.to} to={item.to} end={item.end}
              className={({ isActive }) => `whitespace-nowrap rounded-md px-2.5 py-1.5 font-medium no-underline
                transition-colors ${isActive ? "bg-teal-soft text-teal" : "text-ink-2 hover:bg-surface-2 hover:text-ink"}`}>
              {item.label}
            </NavLink>
          ))}
        </nav>
        <div className="ml-auto flex items-center gap-2">
          {onOverview ? null : <div className="hidden sm:block"><GlobalSearch size="compact" /></div>}
          <ThemeSwitch />
          <UserMenu />
        </div>
      </div>
    </header>
  );
}

const THEMES: { value: ThemeChoice; label: string; icon: typeof Sun }[] = [
  { value: "system", label: "Use the system setting", icon: Monitor },
  { value: "light", label: "Light", icon: Sun },
  { value: "dark", label: "Dark", icon: Moon },
];

function ThemeSwitch() {
  const [theme, setTheme] = useState<ThemeChoice>(storedTheme);
  const index = THEMES.findIndex((option) => option.value === theme);
  const current = THEMES[index] ?? THEMES[0]!;
  const next = THEMES[(index + 1) % THEMES.length]!;
  const Icon = current.icon;
  return (
    <button type="button" className="grid size-9 place-items-center rounded-md text-ink-2 hover:bg-surface-2 hover:text-ink"
      title={`Theme: ${current.label}. Switch to ${next.label.toLowerCase()}.`}
      aria-label={`Theme: ${current.label}. Switch to ${next.label.toLowerCase()}.`}
      onClick={() => {
        setTheme(next.value);
        saveTheme(next.value);
      }}>
      <Icon aria-hidden className="size-4.5" />
    </button>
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
      client.clear();
      client.setQueryData(ME_KEY, null);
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
