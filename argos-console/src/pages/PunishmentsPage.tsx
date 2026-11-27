import { Search } from "lucide-react";
import { useSearchParams } from "react-router";
import { usePunishments } from "../api/queries";
import type { PunishmentType } from "../api/types";
import { PUNISHMENT_NAMES } from "../lib/format";
import { Empty, ErrorNote, Loading } from "../ui/bits";
import { Button } from "../ui/Button";
import { PunishmentList } from "./players/PunishmentList";

const FILTERS = [
  { value: "active", label: "In force" },
  { value: "all", label: "All" },
  { value: "revoked", label: "Revoked" },
];

const TYPES: PunishmentType[] = ["BAN", "IP_BAN", "SECURITY_BAN", "MUTE", "WARN", "KICK"];

export function PunishmentsPage() {
  const [params, setParams] = useSearchParams();
  const filter = params.get("filter") ?? "active";
  const type = (params.get("type") as PunishmentType | null) ?? "";
  const q = params.get("q") ?? "";
  const page = Number(params.get("page") ?? 0);
  const punishments = usePunishments(filter, type, q, page);

  function update(changes: Record<string, string>) {
    const next = new URLSearchParams(params);
    for (const [key, value] of Object.entries(changes)) {
      if (value) {
        next.set(key, value);
      } else {
        next.delete(key);
      }
    }
    if (!("page" in changes)) {
      next.delete("page");
    }
    setParams(next, { replace: true });
  }

  const totalPages = punishments.data ? Math.max(1, Math.ceil(punishments.data.total / punishments.data.pageSize)) : 1;

  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6 px-4 pb-16 pt-6">
      <div className="flex flex-col gap-3">
        <div className="flex items-baseline justify-between gap-2">
          <h1>Punishments</h1>
          {punishments.data ? <span className="text-ink-3">{punishments.data.total} found</span> : null}
        </div>
        <div className="flex flex-wrap gap-2">
          <div role="tablist" aria-label="Punishment filter" className="flex gap-1 rounded-lg bg-surface-2 p-1">
            {FILTERS.map((option) => (
              <button key={option.value} role="tab" type="button" aria-selected={filter === option.value}
                onClick={() => update({ filter: option.value === "active" ? "" : option.value })}
                className={`rounded-md px-3 py-1.5 text-[0.8125rem] font-medium ${filter === option.value
                  ? "bg-surface text-ink shadow-[0_1px_2px_rgb(6_25_31/0.12)]" : "text-ink-2 hover:text-ink"}`}>
                {option.label}
              </button>
            ))}
          </div>
          <label htmlFor="punishment-type" className="sr-only">Type</label>
          <select id="punishment-type" value={type} onChange={(event) => update({ type: event.target.value })}
            className="field h-10 w-auto">
            <option value="">All types</option>
            {TYPES.map((value) => <option key={value} value={value}>{PUNISHMENT_NAMES[value]}</option>)}
          </select>
          <div className="relative min-w-48 flex-1">
            <label htmlFor="punishment-search" className="sr-only">Player or punishment number</label>
            <Search aria-hidden className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-ink-3" />
            <input id="punishment-search" type="search" defaultValue={q} placeholder="Player or #number…"
              onChange={(event) => update({ q: event.target.value.trim() })} className="field pl-8" />
          </div>
        </div>
      </div>
      {punishments.isPending ? <Loading /> : punishments.isError ? <ErrorNote error={punishments.error} />
        : punishments.data.items.length === 0 ? <Empty title="No punishments match" /> : (
          <PunishmentList punishments={punishments.data.items} showPlayer />
        )}
      {totalPages > 1 ? (
        <div className="flex items-center justify-between text-[0.8125rem] text-ink-2">
          <Button size="sm" variant="quiet" disabled={page === 0} onClick={() => update({ page: String(page - 1) })}>Previous</Button>
          <span>Page {page + 1} of {totalPages}</span>
          <Button size="sm" variant="quiet" disabled={page + 1 >= totalPages} onClick={() => update({ page: String(page + 1) })}>Next</Button>
        </div>
      ) : null}
    </div>
  );
}
