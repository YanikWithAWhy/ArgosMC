import { Dialog } from "@base-ui/react/dialog";
import { CornerDownLeft, FolderOpen, Gavel, Search, UserRound, UsersRound, type LucideIcon } from "lucide-react";
import { useDeferredValue, useEffect, useId, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { useNavigate } from "react-router";
import type { SearchResult } from "../core/contract";
import { search } from "../core/http";
import { useCore } from "../core/query";
import { useSession } from "../core/session";
import { Ago } from "../core/time";
import { CTRL, caseState, names, platformName, plural, punishmentName } from "../core/words";
import { Tag } from "../kit/data";
import { cameFrom } from "../kit/focus";
import { Online, PriorityMark, PunishmentState } from "../kit/marks";
import { PLACES, mayOpen, punishmentPage } from "./places";

interface Hit {
  key: string;
  to: string;
  icon: LucideIcon;
  title: ReactNode;
  /** What tells it apart from others like it, in a second line. */
  about?: ReactNode;
  /** How it stands, at the end. */
  detail?: ReactNode;
}

/** One field for everything: a case number, a name, a UUID, a ban ID or a page of the Console. */
export function Finder() {
  const [open, setOpen] = useState(false);
  const popup = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const listen = (event: globalThis.KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && !event.shiftKey && !event.altKey && event.key.toLowerCase() === "k") {
        event.preventDefault();
        setOpen(true);
      }
    };
    window.addEventListener("keydown", listen);
    return () => window.removeEventListener("keydown", listen);
  }, []);
  return (
    <Dialog.Root open={open} onOpenChange={setOpen}>
      <Dialog.Trigger className="finder-open">
        <Search size={16} aria-hidden />
        <span className="grow cut">Find a case, player or ban ID</span>
        <kbd className="wide-only">{CTRL} K</kbd>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Backdrop className="scrim" />
        <Dialog.Viewport className="finder-place">
          <Dialog.Popup ref={popup} finalFocus={() => cameFrom(popup.current)} className="finder">
            <Dialog.Title className="sr-only">Find</Dialog.Title>
            <Results close={() => setOpen(false)} />
          </Dialog.Popup>
        </Dialog.Viewport>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function Results({ close }: { close: () => void }) {
  const { may } = useSession();
  const navigate = useNavigate();
  const id = useId();
  const [text, setText] = useState("");
  const [active, setActive] = useState(0);
  const [asked, setAsked] = useState("");
  const typed = text.trim();
  useEffect(() => {
    const timer = window.setTimeout(() => setAsked(typed), 180);
    return () => window.clearTimeout(timer);
  }, [typed]);
  const query = useCore<SearchResult>(`/search${search({ q: asked })}`, { enabled: asked.length > 0, keep: true, fresh: 10 });
  const found = useDeferredValue(asked ? query.data : undefined);

  const groups = useMemo(() => {
    const words = typed.toLowerCase();
    const pages: Hit[] = PLACES.flatMap(({ group, places }) => places
      .filter((place) => mayOpen(place, may) && `${place.label} ${place.also ?? ""}`.toLowerCase().includes(words))
      .map(({ to, label, icon }) => ({ key: `page-${to}`, to, icon, title: label, detail: group })));
    return [
      {
        name: "Cases",
        hits: (found?.cases ?? []).map<Hit>((row) => ({
          key: `case-${row.id}`, to: `/cases/${row.id}`, icon: FolderOpen, title: `#${row.id} ${row.player.name}`,
          about: (
            <>
              Opened <Ago at={row.openedAt} />, handled by {row.assignee?.name ?? (row.status === "CLOSED" ? "Argos" : "nobody")}
              {row.reports ? `, ${plural(row.reports, "report")}` : ""}{row.flags ? `, ${plural(row.flags, "anticheat flag")}` : ""}
            </>
          ),
          detail: <><PriorityMark priority={row.priority} bare /> {caseState(row)}</>,
        })),
      },
      {
        name: "Players",
        hits: found?.players.length ? [
          ...found.players.map<Hit>((row) => ({
            key: `player-${row.id}`, to: `/players/${row.id}`, icon: UserRound, title: <>{row.name} <Online online={row.online} /></>,
            about: <>{platformName(row.platform)}, {row.online ? "playing now" : <>last seen <Ago at={row.lastSeen} /></>}</>,
            detail: <>{row.openCaseId ? `Case #${row.openCaseId}` : null}{row.banned ? <Tag tone="critical">Banned</Tag> : null}</>,
          })),
          { key: "players", to: `/players${search({ q: typed })}`, icon: UsersRound, title: `All players matching “${typed}”` },
        ] : [],
      },
      {
        name: "Punishments",
        hits: (found?.punishments ?? []).map<Hit>((row) => ({
          key: `punishment-${row.id}`, to: punishmentPage(row.id), icon: Gavel,
          title: `Ban ID ${row.id}, ${row.player.name}`,
          about: <>{punishmentName(row.type)} for {names(row.reasons) || row.justification}, by {row.issuedBy?.name ?? "Argos"} <Ago at={row.startsAt} /></>,
          detail: <PunishmentState punishment={row} />,
        })),
      },
      { name: "Pages", hits: typed ? pages : pages.slice(0, 7) },
    ].filter(({ hits }) => hits.length > 0);
  }, [found, may, typed]);

  const hits = groups.flatMap((group) => group.hits);
  const current = hits[Math.min(active, hits.length - 1)];
  const go = (hit: Hit) => {
    close();
    void navigate(hit.to);
  };
  const key = (event: KeyboardEvent) => {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      const step = event.key === "ArrowDown" ? 1 : -1;
      const next = hits.length ? (Math.min(active, hits.length - 1) + step + hits.length) % hits.length : 0;
      setActive(next);
      document.getElementById(`${id}-${hits[next]?.key}`)?.scrollIntoView({ block: "nearest" });
    } else if (event.key === "Enter" && current) {
      event.preventDefault();
      go(current);
    }
  };

  return (
    <>
      <div className="finder-field">
        <Search size={18} className="muted" aria-hidden />
        <input autoFocus value={text} placeholder="Case number, player, UUID or ban ID" aria-label="Find" spellCheck={false}
          role="combobox" aria-expanded aria-controls={id} aria-activedescendant={current ? `${id}-${current.key}` : undefined}
          onChange={(event) => { setText(event.target.value); setActive(0); }} onKeyDown={key} />
      </div>
      <div id={id} role="listbox" aria-label="Results" className="finder-list">
        {groups.map(({ name, hits: list }) => (
          <div key={name} role="group" aria-label={name}>
            <p className="finder-group" aria-hidden>{name}</p>
            {list.map((hit) => (
              <div key={hit.key} id={`${id}-${hit.key}`} role="option" aria-selected={hit === current} className="menu-item"
                data-highlighted={hit === current || undefined} onClick={() => go(hit)} onPointerMove={() => setActive(hits.indexOf(hit))}>
                <hit.icon size={16} className="muted" aria-hidden />
                <span className="grow finder-hit"><span className="cut">{hit.title}</span>{hit.about ? <span className="menu-hint finder-about">{hit.about}</span> : null}</span>
                <span className="small muted row">{hit.detail}</span>
                {hit === current ? <CornerDownLeft size={14} className="muted" aria-hidden /> : null}
              </div>
            ))}
          </div>
        ))}
        {hits.length === 0 ? (
          <p className="finder-none muted" role="status">
            {query.isFetching || typed !== asked ? "Searching" : query.isError ? "The search did not answer. Try again." : `Nothing matches “${typed}”.`}
          </p>
        ) : null}
      </div>
    </>
  );
}
