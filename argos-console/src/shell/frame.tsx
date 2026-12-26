import { Dialog } from "@base-ui/react/dialog";
import { ChevronsUpDown, LogOut, Menu as MenuIcon, Palette, Siren, UserRound, BellRing, X } from "lucide-react";
import { Suspense, useEffect, useRef, useState } from "react";
import { NavLink, Outlet, ScrollRestoration, useLocation } from "react-router";
import type { EmergencyState } from "../core/contract";
import { useCore } from "../core/query";
import { signOut, useSession } from "../core/session";
import { Left, moment } from "../core/time";
import { ButtonLink } from "../kit/button";
import { Linked, Who } from "../kit/marks";
import { Reveal, m, move, settle } from "../kit/motion";
import { Menu, MenuItem, MenuLine } from "../kit/overlay";
import { Waiting } from "../kit/state";
import { Finder } from "./finder";
import { Inbox } from "./inbox";
import { ConsoleMark } from "./mark";
import { Closed } from "./lost";
import { PLACES, mayOpen, placeOf } from "./places";

function EmergencyBar() {
  const { may } = useSession();
  const { data } = useCore<EmergencyState>("/emergency", { every: 30 });
  const emergency = data?.emergency ?? null;
  return (
    <Reveal show={emergency !== null}>
      {emergency ? (
        <div className="emergency" role="status">
          <Siren size={17} aria-hidden />
          <p className="grow">
            <span className="strong">Emergency mode is on.</span>{" "}
            Staff can punish in game. <Who person={emergency.enabledBy} /> switched it on at {moment(emergency.since)}: <Linked text={emergency.justification} />{" "}
            <Left until={emergency.until} />.
          </p>
          {may("emergency.switch") ? <ButtonLink small to="/manage/emergency">Open</ButtonLink> : null}
        </div>
      ) : null}
    </Reveal>
  );
}

function Navigation({ id, onPick }: { id: string; onPick?: () => void }) {
  const { may } = useSession();
  const appeals = useCore<{ open: number; enabled: boolean }>("/appeals/count", { every: 60, enabled: may("cases.view") });
  const groups = PLACES
    .map(({ group, places }) => ({ group, places: places.filter((place) => mayOpen(place, may)) }))
    .filter(({ places }) => places.length > 0);
  return (
    <nav aria-label="Main" className="nav-groups">
      {groups.map(({ group, places }) => (
        <div key={group} className="nav-group">
          <h2 className="nav-name">{group}</h2>
          <ul>
            {places.map(({ to, label, icon: Icon }) => {
              const count = to === "/appeals" ? appeals.data?.open ?? 0 : 0;
              return (
                <li key={to}>
                  <NavLink to={to} end={to === "/"} className="nav-link" onClick={onPick}>
                    {({ isActive }) => (
                      <>
                        {isActive ? <m.span layoutId={`${id}-here`} className="nav-here" transition={settle} aria-hidden /> : null}
                        <Icon size={17} aria-hidden />
                        <span className="grow">{label}</span>
                        {count > 0 ? <span className="count" aria-label={`${count} open`}>{count}</span> : null}
                      </>
                    )}
                  </NavLink>
                </li>
              );
            })}
          </ul>
        </div>
      ))}
    </nav>
  );
}

function Me() {
  const { me } = useSession();
  return (
    <Menu align="start" trigger={(
      <button type="button" className="me">
        <span className="grow">
          <span className="strong cut">{me.name}</span>
          <span className="small muted cut">{me.role}</span>
        </span>
        <ChevronsUpDown size={15} className="muted" aria-hidden />
      </button>
    )}>
      <MenuItem icon={UserRound} to="/account">Account and security</MenuItem>
      <MenuItem icon={Palette} to="/account/appearance">Appearance</MenuItem>
      <MenuItem icon={BellRing} to="/account/news">Messages</MenuItem>
      <MenuLine />
      <MenuItem icon={LogOut} onSelect={() => void signOut()}>Sign out</MenuItem>
    </Menu>
  );
}

function Brand() {
  return (
    <span className="brand"><ConsoleMark />Argos</span>
  );
}

/** Everything around the page: navigation on the left, search and messages above. */
export function Frame() {
  const { may } = useSession();
  const [navOpen, setNavOpen] = useState(false);
  const { pathname } = useLocation();
  const place = placeOf(pathname);
  const main = useRef<HTMLElement>(null);
  const first = useRef(true);

  // A new page is announced to screen readers by moving the focus to it, not on the very first one.
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    main.current?.focus({ preventScroll: true });
  }, [pathname]);

  return (
    <div className="frame">
      <a href="#main" className="skip">Skip to content</a>
      <aside className="side">
        <Brand />
        <Navigation id="side" />
        <Me />
      </aside>
      <header className="bar">
        <Dialog.Root open={navOpen} onOpenChange={setNavOpen}>
          <Dialog.Trigger className="icon-btn narrow-only" aria-label="Open navigation"><MenuIcon size={19} aria-hidden /></Dialog.Trigger>
          <Dialog.Portal>
            <Dialog.Backdrop className="scrim" />
            <Dialog.Viewport className="drawer-place">
              <Dialog.Popup className="drawer">
                <Dialog.Title className="sr-only">Navigation</Dialog.Title>
                <div className="row"><Brand /><Dialog.Close className="icon-btn end" aria-label="Close navigation"><X size={18} aria-hidden /></Dialog.Close></div>
                <Navigation id="drawer" onPick={() => setNavOpen(false)} />
                <Me />
              </Dialog.Popup>
            </Dialog.Viewport>
          </Dialog.Portal>
        </Dialog.Root>
        {may("cases.view") ? <Finder /> : <span className="grow" />}
        <Inbox />
      </header>
      <main id="main" ref={main} tabIndex={-1} className="main">
        <EmergencyBar />
        <Suspense fallback={<div className="page"><Waiting lines={6} /></div>}>
          <m.div key={pathname} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} transition={move}>
            {place && !mayOpen(place, may) ? <Closed name={place.label} /> : <Outlet />}
          </m.div>
        </Suspense>
      </main>
      <ScrollRestoration />
    </div>
  );
}
