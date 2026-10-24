import { useQuery } from "@tanstack/react-query";
import { Search } from "lucide-react";
import { useDeferredValue, useEffect, useId, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { Link, useLocation, useNavigate } from "react-router";
import { get, query } from "../api/client";
import type { SearchResult } from "../api/types";
import { CaseChips } from "../pages/cases/CaseChips";
import { OnlineDot, PunishmentTag, When } from "./bits";

/**
 * One box for cases, players and punishments: a number shows the case and the punishment with that number (Enter
 * opens the case), a name shows matching cases and players, and Enter takes the text to the player search.
 */
export function GlobalSearch({ size = "large" }: { size?: "large" | "compact" }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [text, setText] = useState("");
  const [open, setOpen] = useState(false);
  const deferred = useDeferredValue(text.trim());
  const root = useRef<HTMLDivElement>(null);
  const listId = useId();
  const results = useQuery({
    queryKey: ["search", deferred],
    queryFn: () => get<SearchResult>(`/search${query({ q: deferred })}`),
    enabled: deferred.length > 0,
    placeholderData: (previous) => previous,
  });

  useEffect(() => {
    setOpen(false);
  }, [location]);

  useEffect(() => {
    function onClick(event: MouseEvent) {
      if (root.current && !root.current.contains(event.target as Node)) {
        setOpen(false);
      }
    }
    document.addEventListener("click", onClick);
    return () => document.removeEventListener("click", onClick);
  }, []);

  function submit(event: FormEvent) {
    event.preventDefault();
    const value = text.trim();
    if (!value) {
      return;
    }
    const caseNumber = /^#?(\d+)$/.exec(value)?.[1];
    navigate(caseNumber ? `/cases/${caseNumber}` : `/players?q=${encodeURIComponent(value)}`);
    setText("");
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key === "Escape") {
      setOpen(false);
    }
  }

  const data = results.data;
  const showPanel = open && deferred.length > 0 && data !== undefined;
  const large = size === "large";
  return (
    <div ref={root} className="relative w-full" onKeyDown={onKeyDown}>
      <form role="search" onSubmit={submit}>
        <label htmlFor={`${listId}-input`} className="sr-only">Search cases, players and punishments</label>
        <Search aria-hidden className={`pointer-events-none absolute top-1/2 -translate-y-1/2 text-ink-3
          ${large ? "left-3.5 size-5" : "left-2.5 size-4"}`} />
        <input id={`${listId}-input`} type="search" value={text} autoComplete="off" spellCheck={false}
          placeholder={large ? "Search: a name, an earlier name, #case, ban ID or UUID…" : "Search…"}
          aria-expanded={showPanel} aria-controls={listId}
          onChange={(event) => {
            setText(event.target.value);
            setOpen(true);
          }}
          onFocus={() => setOpen(true)}
          className={`field ${large ? "h-12 min-h-12 pl-11 text-base" : "h-9 min-h-9 w-60 pl-8 text-[0.875rem]"}`} />
      </form>
      {showPanel ? (
        <div id={listId} className="absolute left-0 right-0 top-full z-40 mt-1 flex max-h-[70dvh] flex-col gap-3
          overflow-y-auto rounded-xl border border-line bg-surface p-2 shadow-[0_16px_40px_-20px_rgb(6_25_31/0.45)]
          sm:min-w-[26rem]">
          {data.cases.length > 0 ? (
            <section aria-label="Cases">
              <p className="px-2 pb-1 text-xs font-semibold text-ink-3">Cases</p>
              <ul className="m-0 list-none p-0">
                {data.cases.map((row) => (
                  <li key={row.id}>
                    <Link to={`/cases/${row.id}`} className="flex flex-col gap-1 rounded-md px-2 py-2 no-underline hover:bg-surface-2">
                      <span className="flex items-baseline justify-between gap-2">
                        <span className="font-medium" translate="no">{row.player.name}</span>
                        <span className="text-xs text-ink-3">#{row.id}, <When at={row.openedAt} /></span>
                      </span>
                      <CaseChips row={row} />
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          {data.players.length > 0 ? (
            <section aria-label="Players">
              <p className="px-2 pb-1 text-xs font-semibold text-ink-3">Players</p>
              <ul className="m-0 list-none p-0">
                {data.players.map((player) => (
                  <li key={player.id}>
                    <Link to={`/players/${player.id}`} className="flex items-center gap-3 rounded-md px-2 py-2 no-underline hover:bg-surface-2">
                      <span className="font-medium" translate="no">{player.name}</span>
                      <OnlineDot online={player.online} />
                      {player.banned ? <span className="text-xs font-medium text-p1">Banned</span> : null}
                      <span className="ml-auto text-xs text-ink-3">last seen <When at={player.lastSeen} /></span>
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          {data.punishments.length > 0 ? (
            <section aria-label="Punishments">
              <p className="px-2 pb-1 text-xs font-semibold text-ink-3">Punishments</p>
              <ul className="m-0 list-none p-0">
                {data.punishments.map((punishment) => (
                  <li key={punishment.id}>
                    <Link to={`/punishments?q=${encodeURIComponent(`#${punishment.id}`)}&filter=all`}
                      className="flex items-center gap-3 rounded-md px-2 py-2 no-underline hover:bg-surface-2">
                      <PunishmentTag type={punishment.type} />
                      <span className="font-medium" translate="no">{punishment.player.name}</span>
                      <span className="min-w-0 truncate text-[0.8125rem] text-ink-2">{punishment.reasons.join(", ")}</span>
                      <span className="ml-auto shrink-0 text-xs text-ink-3">
                        Ban ID #{punishment.id}{punishment.active ? "" : punishment.revokedAt ? ", revoked" : ", over"}
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          {data.cases.length === 0 && data.players.length === 0 && data.punishments.length === 0 ? (
            <p className="px-2 py-2 text-ink-2">Nothing found for “{deferred}”.</p>
          ) : null}
          <Link to={`/players?q=${encodeURIComponent(deferred)}`} className="link px-2 pb-1 text-[0.875rem]">
            All players matching “{deferred}”
          </Link>
        </div>
      ) : null}
    </div>
  );
}
