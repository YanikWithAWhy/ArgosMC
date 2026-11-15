import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowDown, ArrowUp, Link as LinkIcon, Plus, RefreshCw, Trash2, Upload } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { del, get, post, put, query } from "../../api/client";
import { useCatalog } from "../../api/queries";
import type { PanoptesAction, PanoptesBlock, PanoptesHits, PanoptesList, PanoptesOverview, PanoptesRule } from "../../api/types";
import { formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { Empty, ErrorNote, Loading, Section, When } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Field, Input, TextArea } from "../../ui/Field";
import { ACTION_DONE, describeAction, describeCondition, PANOPTES_KEY, TRIGGER_NAMES } from "./panoptes/model";

/**
 * Panoptes, named after Argos the all-seeing: rules Argos runs on the game servers when something happens to a
 * player, such as a chat message, a join or a flag. A rule checks conditions, if by if, and acts: from reminding the
 * player to blocking, telling staff, opening a case or punishing. In development mode it only records.
 */
export default function PanoptesPage() {
  const { can } = useSession();
  const overview = useQuery({ queryKey: PANOPTES_KEY, queryFn: () => get<PanoptesOverview>("/panoptes"), enabled: can("cases.view") });
  if (!can("cases.view")) {
    return <p className="text-ink-2">Your role cannot see cases, so it cannot see Panoptes either.</p>;
  }
  return (
    <div className="flex flex-col gap-10">
      <div className="flex max-w-[68ch] flex-col gap-1">
        <h2 className="text-[1.25rem]">Panoptes <span className="font-normal text-ink-3">(Automation)</span></h2>
        <p className="text-ink-2">
          Panoptes runs rules on the game servers when something happens to a player: a chat message, a private
          message, a sign, a book or a command before anyone sees it, a join, an anticheat flag or a report. A rule
          checks conditions, if by if, and acts: it reminds the player, censors or blocks the text, tells staff, opens
          a case or punishes. Punishments come with a case that is closed at once, so the player’s history says why.
          In development mode a rule only records what it would have done.
        </p>
      </div>
      {overview.isPending ? <Loading /> : overview.isError ? <ErrorNote error={overview.error} /> : (
        <>
          <Rules overview={overview.data} />
          <WordLists overview={overview.data} />
          <Hits rules={overview.data.rules} />
        </>
      )}
    </div>
  );
}

function useSave() {
  const client = useQueryClient();
  return (next: PanoptesOverview) => client.setQueryData(PANOPTES_KEY, next);
}

function Rules({ overview }: { overview: PanoptesOverview }) {
  const save = useSave();
  const catalog = useCatalog();
  const reasonName = (id: number | null | undefined) => catalog.data?.find((reason) => reason.id === id)?.name ?? "a reason";
  const moveRule = useMutation({
    mutationFn: ({ id, up }: { id: number; up: boolean }) => post<PanoptesOverview>(`/panoptes/rules/${id}/move?up=${up}`),
    onSuccess: save,
  });
  return (
    <Section title="Rules" id="panoptes-rules" actions={overview.mayManage ? (
      <Link to="/manage/panoptes/rules/new" className="inline-flex min-h-8 items-center gap-1.5 rounded-md border
        border-line-strong px-2.5 text-[0.8125rem] font-medium text-ink no-underline hover:bg-surface-2">
        <Plus aria-hidden className="size-4" /> Add a rule
      </Link>
    ) : null}>
      <p className="max-w-[68ch] text-[0.875rem] text-ink-3">
        Rules run from top to bottom. Put a rule that stops the others above them.
      </p>
      {overview.rules.length === 0 ? <Empty title="No rules yet">Add a rule and Panoptes starts watching.</Empty> : (
        <ol className="m-0 flex list-none flex-col p-0">
          {overview.rules.map((rule, index) => (
            <li key={rule.id} className={`flex flex-wrap items-start gap-x-6 gap-y-2 border-b border-line py-3
              last:border-0 ${rule.enabled ? "" : "text-ink-3"}`}>
              <div className="flex min-w-[14rem] flex-1 flex-col gap-1">
                <span className="flex flex-wrap items-center gap-2">
                  <span className="font-medium">{rule.name}</span>
                  {!rule.enabled ? <span className="text-xs">inactive</span>
                    : rule.testMode ? <span className="rounded bg-surface-2 px-1.5 py-0.5 text-xs font-semibold
                      text-ink-2" title="Records what it would do, but does nothing">development</span> : null}
                </span>
                <span className="text-[0.8125rem] text-ink-3">
                  When: {rule.triggers.map((trigger) => TRIGGER_NAMES[trigger]?.toLowerCase() ?? trigger).join(", ")}
                </span>
                <RuleSummary blocks={rule.blocks} reasonName={reasonName} />
              </div>
              {overview.mayManage ? (
                <span className="flex items-center gap-0.5">
                  <Button size="sm" variant="quiet" disabled={index === 0 || moveRule.isPending} title="Move up"
                    onClick={() => moveRule.mutate({ id: rule.id, up: true })} icon={<ArrowUp aria-hidden className="size-4" />}>
                    <span className="sr-only">Move {rule.name} up</span>
                  </Button>
                  <Button size="sm" variant="quiet" disabled={index === overview.rules.length - 1 || moveRule.isPending}
                    title="Move down" onClick={() => moveRule.mutate({ id: rule.id, up: false })}
                    icon={<ArrowDown aria-hidden className="size-4" />}>
                    <span className="sr-only">Move {rule.name} down</span>
                  </Button>
                  <Link to={`/manage/panoptes/rules/${rule.id}`} className="px-2.5 text-[0.8125rem] font-medium">Edit</Link>
                </span>
              ) : null}
            </li>
          ))}
        </ol>
      )}
      {moveRule.isError ? <ErrorNote error={moveRule.error} /> : null}
    </Section>
  );
}

/** The blocks of a rule in words, nested like in the editor. */
function RuleSummary({ blocks, reasonName }: {
  blocks: PanoptesBlock[];
  reasonName: (id: number | null | undefined) => string;
}) {
  if (blocks.length === 0) {
    return null;
  }
  return (
    <ul className="m-0 flex list-none flex-col gap-0.5 p-0 text-[0.8125rem] text-ink-2">
      {blocks.map((block, index) => block.do ? (
        <li key={index}>→ {describeAction(block.do, reasonName)}</li>
      ) : (
        <li key={index} className="flex flex-col gap-0.5">
          <span><span className="font-semibold text-teal">if</span> {describeCondition(block.if!)}</span>
          <div className="border-l border-line pl-3">
            <RuleSummary blocks={block.then ?? []} reasonName={reasonName} />
          </div>
          {block.else?.length ? (
            <>
              <span className="font-semibold text-ink-3">otherwise</span>
              <div className="border-l border-line pl-3">
                <RuleSummary blocks={block.else} reasonName={reasonName} />
              </div>
            </>
          ) : null}
        </li>
      ))}
    </ul>
  );
}

function WordLists({ overview }: { overview: PanoptesOverview }) {
  const save = useSave();
  const builtin = overview.lists.filter((list) => list.kind === "BUILTIN");
  const own = overview.lists.find((list) => list.kind === "OWN");
  const added = overview.lists.filter((list) => list.kind === "URL" || list.kind === "UPLOAD");
  const toggle = useMutation({
    mutationFn: (list: PanoptesList) => put<PanoptesOverview>(`/panoptes/lists/${list.id}`, { enabled: !list.enabled }),
    onSuccess: save,
  });
  return (
    <Section title="Word lists" id="panoptes-lists">
      <p className="max-w-[68ch] text-ink-2">
        The word rule looks for every word and phrase in the lists turned on here. It also catches them written with
        digits, look-alike letters, stretched out or spelled with spaces, but not inside other words. Lists from a link
        reload once a day.
      </p>
      <div className="flex flex-col gap-2">
        <h3>Languages</h3>
        <ul className="m-0 grid list-none grid-cols-[repeat(auto-fill,minmax(11rem,1fr))] gap-2 p-0">
          {builtin.map((list) => (
            <li key={list.id}>
              <label className={`flex h-full cursor-pointer items-start gap-2.5 rounded-md border px-3 py-2
                ${list.enabled ? "border-teal bg-teal-soft/60" : "border-line hover:bg-surface-2"}
                ${overview.mayManage ? "" : "cursor-default"}`}>
                <input type="checkbox" checked={list.enabled} disabled={!overview.mayManage || toggle.isPending}
                  onChange={() => toggle.mutate(list)} className="mt-1 accent-[var(--teal)]" />
                <span className="flex flex-col">
                  <span className="font-medium">{list.name}</span>
                  <span className={`text-xs ${list.error ? "text-danger" : "text-ink-3"}`}
                    title={list.error ?? undefined}>
                    {list.error ? "could not be loaded" : list.fetchedAt ? `${list.size} words` : list.enabled
                      ? "loading…" : "off"}
                  </span>
                </span>
              </label>
            </li>
          ))}
        </ul>
        <p className="text-[0.8125rem] text-ink-3">
          Language lists from <a className="link" href="https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words"
            target="_blank" rel="noreferrer">List of Dirty, Naughty, Obscene, and Otherwise Bad Words</a>, licensed CC
              BY 4.0. They are rough, so check what a rule catches in development mode before it blocks anything.
        </p>
        {toggle.isError ? <ErrorNote error={toggle.error} /> : null}
      </div>
      {own ? <OwnWords list={own} mayManage={overview.mayManage} /> : null}
      <AddedLists lists={added} mayManage={overview.mayManage} />
    </Section>
  );
}

function OwnWords({ list, mayManage }: { list: PanoptesList; mayManage: boolean }) {
  const save = useSave();
  const [text, setText] = useState((list.words ?? []).join("\n"));
  const store = useMutation({
    mutationFn: () => put<PanoptesOverview>(`/panoptes/lists/${list.id}`, { words: text.split("\n") }),
    onSuccess: save,
  });
  return (
    <div className="flex flex-col gap-2">
      <h3>Own words</h3>
      <Field label="One word or phrase per line" hint="Words from your community that the lists miss.">
        <TextArea value={text} onChange={(event) => setText(event.target.value)} rows={5} readOnly={!mayManage}
          spellCheck={false} />
      </Field>
      {store.isError ? <ErrorNote error={store.error} /> : null}
      {mayManage ? (
        <div><Button size="sm" pending={store.isPending} onClick={() => store.mutate()}>Save own words</Button></div>
      ) : null}
      {store.isSuccess ? <p role="status" className="text-[0.8125rem] text-good">Saved. The servers use them now.</p> : null}
    </div>
  );
}

function AddedLists({ lists, mayManage }: { lists: PanoptesList[]; mayManage: boolean }) {
  const save = useSave();
  const [url, setUrl] = useState("");
  const [name, setName] = useState("");
  const addLink = useMutation({
    mutationFn: () => post<PanoptesOverview>("/panoptes/lists", { name, url }),
    onSuccess: (next) => {
      save(next);
      setUrl("");
      setName("");
    },
  });
  const upload = useMutation({
    mutationFn: async (file: File) => post<PanoptesOverview>("/panoptes/lists/upload", {
      name: file.name.replace(/\.[^.]+$/, ""), text: await file.text(),
    }),
    onSuccess: save,
  });
  const refresh = useMutation({
    mutationFn: (id: number) => post<PanoptesOverview>(`/panoptes/lists/${id}/refresh`),
    onSuccess: save,
  });
  const remove = useMutation({ mutationFn: (id: number) => del<PanoptesOverview>(`/panoptes/lists/${id}`), onSuccess: save });
  const toggle = useMutation({
    mutationFn: (list: PanoptesList) => put<PanoptesOverview>(`/panoptes/lists/${list.id}`, { enabled: !list.enabled }),
    onSuccess: save,
  });
  return (
    <div className="flex flex-col gap-3">
      <h3>More lists</h3>
      {lists.length === 0 ? <p className="text-ink-2">None yet. Add a list by link or upload a text file.</p> : (
        <ul className="m-0 flex list-none flex-col p-0">
          {lists.map((list) => (
            <li key={list.id} className="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-line py-2 last:border-0">
              <label className="flex min-w-[12rem] flex-1 items-center gap-2.5">
                <input type="checkbox" checked={list.enabled} disabled={!mayManage} onChange={() => toggle.mutate(list)}
                  className="accent-[var(--teal)]" />
                <span className="flex flex-col">
                  <span className="font-medium">{list.name}</span>
                  <span className="break-all text-xs text-ink-3">{list.url ?? "uploaded"}</span>
                </span>
              </label>
              <span className={`text-[0.8125rem] ${list.error ? "text-danger" : "text-ink-2"}`}>
                {list.error ? `Could not be loaded: ${list.error}` : `${list.size} words`}
                {list.fetchedAt ? <span className="text-ink-3">, <When at={list.fetchedAt} /></span> : null}
              </span>
              {mayManage ? (
                <span className="flex gap-1">
                  {list.url ? (
                    <Button size="sm" variant="quiet" title="Load again" icon={<RefreshCw aria-hidden className="size-4" />}
                      pending={refresh.isPending && refresh.variables === list.id} onClick={() => refresh.mutate(list.id)}>
                      <span className="sr-only">Load {list.name} again</span>
                    </Button>
                  ) : null}
                  <Button size="sm" variant="quiet" title="Remove" icon={<Trash2 aria-hidden className="size-4" />}
                    onClick={() => remove.mutate(list.id)}>
                    <span className="sr-only">Remove {list.name}</span>
                  </Button>
                </span>
              ) : null}
            </li>
          ))}
        </ul>
      )}
      {mayManage ? (
        <div className="flex flex-col gap-3 rounded-lg border border-line p-4">
          <form onSubmit={(event) => {
            event.preventDefault();
            addLink.mutate();
          }} className="grid gap-3 sm:grid-cols-[1fr_12rem_auto] sm:items-end">
            <Field label="Link to a list">
              <Input type="url" value={url} onChange={(event) => setUrl(event.target.value)} placeholder="https://…"
                required />
            </Field>
            <Field label="Name (optional)">
              <Input value={name} onChange={(event) => setName(event.target.value)} maxLength={64} />
            </Field>
            <Button type="submit" pending={addLink.isPending} icon={<LinkIcon aria-hidden className="size-4" />}>
              Add link
            </Button>
          </form>
          <p className="-mt-1 text-[0.8125rem] text-ink-3">
            Links must start with https and give one word or phrase per line, or a JSON array of strings.
          </p>
          <label className="flex w-fit cursor-pointer items-center gap-2 rounded-md border border-line-strong px-3.5
            py-2 font-medium hover:bg-surface-2 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-[var(--focus)]">
            <Upload aria-hidden className="size-4" />
            {upload.isPending ? "Uploading…" : "Upload a text file"}
            <input type="file" accept=".txt,.csv,.json,text/plain,application/json" className="sr-only"
              onChange={(event) => {
                const file = event.target.files?.[0];
                if (file) {
                  upload.mutate(file);
                }
                event.target.value = "";
              }} />
          </label>
          {addLink.isError ? <ErrorNote error={addLink.error} /> : null}
          {upload.isError ? <ErrorNote error={upload.error} /> : null}
        </div>
      ) : null}
      {refresh.isError || remove.isError || toggle.isError
        ? <ErrorNote error={refresh.error ?? remove.error ?? toggle.error} /> : null}
    </div>
  );
}

/** What a rule did, in a few words; in development mode what it would have done. */
function outcome(actions: PanoptesAction[]): string {
  const done = [...new Set(actions.map((action) => ACTION_DONE[action.type] ?? action.type))];
  return done.length === 0 ? "counted" : done.join(", ");
}

function Hits({ rules }: { rules: PanoptesRule[] }) {
  const [rule, setRule] = useState("");
  const hits = useInfiniteQuery({
    queryKey: ["panoptes", "hits", rule],
    queryFn: ({ pageParam }) => get<PanoptesHits>(`/panoptes/hits${query({ rule, before: pageParam })}`),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
    refetchInterval: 30_000,
  });
  const entries = hits.data?.pages.flatMap((page) => page.hits) ?? [];
  return (
    <Section title="What Panoptes did" id="panoptes-hits" actions={(
      <select value={rule} onChange={(event) => setRule(event.target.value)} className="field w-auto" aria-label="Rule">
        <option value="">All rules</option>
        {rules.map((entry) => <option key={entry.id} value={entry.id}>{entry.name}</option>)}
      </select>
    )}>
      {hits.isPending ? <Loading /> : hits.isError ? <ErrorNote error={hits.error} /> : entries.length === 0 ? (
        <Empty title="Nothing yet">Everything the rules do shows up here, including rules in development mode.</Empty>
      ) : (
        <div className="overflow-x-auto">
          <table className="dense w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">When</th>
                <th scope="col" className="py-2 pr-4 font-medium">Player</th>
                <th scope="col" className="py-2 pr-4 font-medium">What happened</th>
                <th scope="col" className="py-2 pr-4 font-medium">Rule</th>
                <th scope="col" className="py-2 font-medium">Outcome</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((hit) => (
                <tr key={hit.id} className="border-b border-line align-top">
                  <td className="whitespace-nowrap py-2 pr-4 text-ink-2" title={formatDateTime(hit.at)}><When at={hit.at} /></td>
                  <td className="py-2 pr-4">
                    <Link to={`/players/${hit.player.id}`} className="font-medium no-underline hover:underline">{hit.player.name}</Link>
                    <span className="block text-[0.8125rem] text-ink-3">
                      {(TRIGGER_NAMES[hit.trigger] ?? hit.trigger).toLowerCase()}{hit.server ? ` on ${hit.server}` : ""}
                    </span>
                  </td>
                  <td className="max-w-[28rem] break-words py-2 pr-4">
                    {hit.text ?? <span className="text-ink-2">{hit.detail ?? "–"}</span>}
                  </td>
                  <td className="py-2 pr-4 text-ink-2">{hit.rule}</td>
                  <td className="py-2 text-[0.875rem]">
                    <span className={hit.testMode ? "text-ink-3" : ""}>
                      {hit.testMode ? "would have: " : ""}{outcome(hit.actions)}
                    </span>
                    {hit.caseId ? <> <Link to={`/cases/${hit.caseId}`} className="link">case #{hit.caseId}</Link></> : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {hits.hasNextPage ? (
        <div><Button size="sm" pending={hits.isFetchingNextPage} onClick={() => void hits.fetchNextPage()}>Show older</Button></div>
      ) : null}
    </Section>
  );
}
