import { Search } from "lucide-react";
import { Link, useSearchParams } from "react-router";
import { usePlayerSearch } from "../../api/queries";
import { Empty, ErrorNote, Loading, OnlineDot, When } from "../../ui/bits";

/** Finding a player by name, an earlier name, or UUID. Supporters use this to answer questions in support. */
export function PlayersPage() {
  const [params, setParams] = useSearchParams();
  const q = params.get("q") ?? "";
  const results = usePlayerSearch(q);

  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6 px-4 pb-16 pt-6">
      <div className="flex flex-col gap-3">
        <h1>Players</h1>
        <div className="relative">
          <label htmlFor="players-search" className="sr-only">Name, earlier name or UUID</label>
          <Search aria-hidden className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-ink-3" />
          <input id="players-search" type="search" defaultValue={q} autoFocus autoComplete="off"
            placeholder="Name, earlier name or UUID…"
            onChange={(event) => setParams(event.target.value.trim() ? { q: event.target.value.trim() } : {}, { replace: true })}
            className="field pl-9" />
        </div>
        <p className="text-[0.8125rem] text-ink-3">
          {q ? "Shows names that start with what you typed." : "Players seen most recently."}
        </p>
      </div>
      {results.isPending ? <Loading /> : results.isError ? <ErrorNote error={results.error} /> : results.data.length === 0 ? (
        <Empty title={`Nobody called “${q}” has played here`}>Check the spelling, or search for an earlier name.</Empty>
      ) : (
        <ul className="m-0 flex list-none flex-col p-0">
          {results.data.map((player) => (
            <li key={player.id} className="border-b border-line last:border-0">
              <Link to={`/players/${player.id}`} className="flex flex-wrap items-center gap-x-4 gap-y-1 px-1 py-3
                no-underline hover:bg-surface-2">
                <span className="min-w-40 font-semibold">{player.name}</span>
                <OnlineDot online={player.online} />
                {player.banned ? <span className="text-[0.8125rem] font-medium text-p1">Banned</span> : null}
                {player.openCaseId ? <span className="text-[0.8125rem] text-teal">Open case #{player.openCaseId}</span> : null}
                <span className="ml-auto text-[0.8125rem] text-ink-3">
                  {player.platform === "bedrock" ? "Bedrock, " : ""}last seen <When at={player.lastSeen} />
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
