import { ArrowLeft, Crown, Plus, Search, Trash2, TriangleAlert, X as CloseIcon } from "lucide-react";
import {
  useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type FormEvent, type KeyboardEvent, type ReactNode,
} from "react";
import { Link, useBlocker, useNavigate, useParams } from "react-router";
import { del, post, put } from "../../api/client";
import {
  DEFAULT_RULES, type Permission, type PermissionView, type RoleRules, type Roles, type RoleView,
} from "../../api/types";
import { useSession } from "../../session/session";
import { isStepUpCancelled } from "../../session/stepUp";
import { ErrorNote, Loading, Notice } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { Dialog, DialogActions } from "../../ui/Dialog";
import { Field, Input, Select } from "../../ui/Field";
import { useTab } from "../../ui/Tabs";
import { Unfold } from "../../ui/Unfold";
import { DESTRUCTIVE, PERMISSION_TITLES, topicIcon } from "./permissionTexts";
import { PunishmentRules, RULE_WORDS, rulesFor, type RuleProps } from "./RoleRules";
import { useRoleChange, useRoles } from "./roles";

/*
 * One role on its own page, its permissions sorted into topics like the settings of a chat server: a switch per
 * permission, the rules of a permission right under it once it is on, and a bar to save that shows up with the first
 * change. The roles above switch between them; unsaved changes ask before they are left behind.
 */

const GENERAL = "General";

interface Draft {
  name: string;
  /** The part after the node prefix; empty for a new role, where the Core takes the name */
  node: string;
  permissions: Set<Permission>;
  secondApproval: boolean;
  rules: RoleRules;
}

const RULE_KEYS: (keyof RoleRules)[] = ["correctionMinutes", "correctOthers", "revoke", "revokeOwnAnytime", "handTo",
  "takeOverFrom", "punishStaff", "approvedBy", "decideUnassigned", "answerOwnAppeals"];

function draftOf(role: RoleView | null): Draft {
  return {
    name: role?.name ?? "",
    node: role?.node ?? "",
    permissions: new Set(role?.permissions ?? []),
    // A new role starts with it on: a permanent ban is worth a second look.
    secondApproval: role?.secondApproval ?? true,
    rules: role?.rules ?? DEFAULT_RULES,
  };
}

/** What would be saved, in a form that compares equal for equal drafts. */
function fingerprint(draft: Draft): string {
  return JSON.stringify([draft.name.trim(), draft.node, [...draft.permissions].sort(),
    draft.secondApproval && draft.permissions.has("punish.permanent"), RULE_KEYS.map((key) => draft.rules[key])]);
}

export default function RoleEditorPage() {
  const { can } = useSession();
  const allowed = can("staff.manage");
  const roles = useRoles(allowed);
  const param = useParams().id ?? "new";
  if (!allowed) {
    return <p className="text-ink-2">Only Managers manage roles.</p>;
  }
  if (roles.isPending) {
    return <Loading />;
  }
  if (roles.isError) {
    return <ErrorNote error={roles.error} />;
  }
  const role = param === "new" ? null : roles.data.roles.find((other) => other.id === Number(param)) ?? null;
  if (param !== "new" && role === null) {
    return (
      <p className="text-ink-2">
        This role does not exist any more. <Link className="link" to="/manage/roles">All roles</Link>
      </p>
    );
  }
  return <Editor key={param} role={role} roles={roles.data} />;
}

function Editor({ role, roles }: { role: RoleView | null; roles: Roles }) {
  const navigate = useNavigate();
  const owner = role?.owner ?? false;
  const [draft, setDraft] = useState<Draft>(() => draftOf(role));
  const [query, setQuery] = useState("");
  const [deleting, setDeleting] = useState(false);
  const save = useRoleChange();
  const remove = useRoleChange();
  const leaving = useRef(false);
  const dirty = !owner && fingerprint(draft) !== fingerprint(draftOf(role));

  // Leaving the page asks first while something is unsaved; switching topics does not.
  const blocker = useBlocker(({ currentLocation, nextLocation }) =>
    dirty && !leaving.current && currentLocation.pathname !== nextLocation.pathname);
  useEffect(() => {
    if (!dirty) {
      return undefined;
    }
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);

  const groups = useMemo(() => [...new Set(roles.permissions.map((permission) => permission.group))],
    [roles.permissions]);
  const has = (key: Permission) => owner || draft.permissions.has(key);
  const topics = useMemo(() => [GENERAL, ...groups], [groups]);
  const [topic, setTopic] = useTab(topics.map((id) => ({ id, label: id })), "topic");

  const ruleProps: RuleProps = {
    draft,
    locked: owner,
    setRules: (rules) => setDraft((current) => ({ ...current, rules })),
    setSecondApproval: (on) => setDraft((current) => ({ ...current, secondApproval: on })),
  };

  function toggle(key: Permission, on: boolean) {
    setDraft((current) => {
      const permissions = new Set(current.permissions);
      // Switching on Ban permanently switches its second approval on with it; it can be turned off below.
      const approval = key === "punish.permanent" && on && !current.permissions.has(key) ? true : current.secondApproval;
      if (on) {
        permissions.add(key);
      } else {
        permissions.delete(key);
      }
      return { ...current, permissions, secondApproval: approval };
    });
  }

  const suggested = draft.name.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "");
  const nodeError = draft.node === roles.probe ? `${roles.nodePrefix}${roles.probe} is reserved for recognising wildcards`
    : roles.roles.some((other) => other.node === (draft.node || suggested) && other.id !== role?.id)
      ? `Another role already uses ${roles.nodePrefix}${draft.node || suggested}` : null;
  const nameMissing = !draft.name.trim();

  function submit(event: FormEvent) {
    event.preventDefault();
    if (nameMissing || nodeError) {
      setTopic(GENERAL);
      return;
    }
    const body = {
      name: draft.name, node: draft.node, permissions: [...draft.permissions], rules: draft.rules,
      secondApproval: draft.secondApproval && draft.permissions.has("punish.permanent"),
    };
    save.mutate({
      action: (code) => role ? put<Roles>(`/roles/${role.id}`, body, code) : post<Roles>("/roles", body, code),
      what: role ? `Change the role ${role.name}` : `Create the role ${draft.name.trim()}`,
    }, {
      onSuccess: (next) => {
        if (role) {
          setDraft(draftOf(next.roles.find((other) => other.id === role.id) ?? null));
        } else {
          const created = next.roles.find((other) => other.name === draft.name.trim());
          leaving.current = true;
          void navigate(created ? `/manage/roles/${created.id}` : "/manage/roles", { replace: true });
        }
      },
    });
  }

  const matches = query.trim() ? roles.permissions.filter((permission) => {
    const words = `${PERMISSION_TITLES[permission.key] ?? ""} ${permission.description} ${permission.key} `
      + `${RULE_WORDS[permission.key] ?? ""}`;
    return words.toLowerCase().includes(query.trim().toLowerCase());
  }) : null;

  const rows = (permissions: PermissionView[]) => (
    <ul className="panel-in m-0 list-none p-0">
      {permissions.map((permission) => (
        <PermissionRow key={permission.key} permission={permission} on={has(permission.key)}
          locked={owner || !permission.assignable} onChange={(on) => toggle(permission.key, on)}>
          {owner ? null : rulesFor(permission.key, ruleProps)}
        </PermissionRow>
      ))}
    </ul>
  );

  let panel: ReactNode;
  if (matches) {
    panel = matches.length === 0 ? (
      <p className="py-6 text-ink-2">No permission matches “{query.trim()}”.</p>
    ) : (
      <div className="flex flex-col gap-6">
        {groups.filter((group) => matches.some((permission) => permission.group === group)).map((group) => (
          <section key={group} aria-label={group}>
            <h3 className="text-[0.8125rem] font-semibold uppercase tracking-wide text-ink-3">{group}</h3>
            {rows(matches.filter((permission) => permission.group === group))}
          </section>
        ))}
      </div>
    );
  } else if (topic === GENERAL) {
    panel = (
      <General role={role} roles={roles} draft={draft} setDraft={setDraft} nodeError={nodeError}
        suggested={suggested} onDelete={() => setDeleting(true)} />
    );
  } else {
    panel = (
      <div className="flex flex-col">
        {topic === "Punishments" && !owner ? (
          <PunishmentRules props={ruleProps} onShowCases={() => setTopic("Cases")} />
        ) : null}
        {rows(roles.permissions.filter((permission) => permission.group === topic))}
      </div>
    );
  }

  const title = role ? role.name : draft.name.trim() || "New role";
  return (
    <form onSubmit={submit} className="flex flex-col gap-5">
      <div className="flex flex-col gap-3">
        <Link to="/manage/roles" className="flex w-fit items-center gap-1.5 text-[0.875rem] text-ink-2 no-underline
          hover:text-ink">
          <ArrowLeft aria-hidden className="size-4" /> Roles
        </Link>
        <RoleSwitcher roles={roles.roles} current={role?.id ?? null} />
      </div>

      <header className="flex flex-wrap items-end justify-between gap-3">
        <div className="flex min-w-0 flex-col gap-1">
          <h2 className="flex items-center gap-2 text-[1.375rem]">
            {owner ? <Crown aria-hidden className="size-5 text-bronze" /> : null}
            <span className="truncate">{title}</span>
          </h2>
          <p className="text-[0.875rem] text-ink-3">
            {role ? <>{members(role.members)} · {rankText(role, roles.roles)}</>
              : "New roles start at the bottom. Move them up on the roles list."}
          </p>
        </div>
        <p className="text-[0.875rem] text-ink-2">
          {owner ? "Every permission, now and later" : `${draft.permissions.size} of ${
            roles.permissions.filter((permission) => permission.assignable).length} permissions`}
        </p>
      </header>

      {owner ? (
        <Notice icon={<Crown aria-hidden className="text-bronze" />}>
          <p>Manager always has every permission, also those a later version brings, and ranks above every other role.
            It cannot be changed.</p>
        </Notice>
      ) : null}

      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-[14.5rem_minmax(0,1fr)]">
        <aside className="flex min-w-0 flex-col gap-3 lg:sticky lg:top-4 lg:self-start">
          <SearchBox value={query} onChange={setQuery} />
          <TopicList topics={topics} current={matches ? null : topic}
            onChange={(next) => { setQuery(""); setTopic(next); }}
            count={(group) => {
              const assignable = roles.permissions.filter((permission) => permission.group === group
                && permission.assignable);
              return assignable.length === 0 ? null
                : [assignable.filter((permission) => has(permission.key)).length, assignable.length];
            }}
            warn={(group) => !owner && roles.permissions.some((permission) => permission.group === group
              && permission.assignable && DESTRUCTIVE[permission.key] !== undefined && has(permission.key))} />
        </aside>
        <div className="min-w-0 rounded-xl border border-line bg-surface px-4 py-2 sm:px-5">
          {matches ? (
            <p className="pt-3 text-[0.8125rem] text-ink-3">
              {matches.length === 1 ? "One permission" : `${matches.length} permissions`} across all topics
            </p>
          ) : null}
          <div key={matches ? "search" : topic} className={`panel-in ${topic === GENERAL && !matches ? "py-4" : "py-2"}`}>
            {panel}
          </div>
        </div>
      </div>

      {save.isError && !isStepUpCancelled(save.error) ? <ErrorNote error={save.error} /> : null}

      {!owner && (dirty || !role) ? (
        <div role="region" aria-label="Unsaved changes" className={`bar-rise sticky bottom-4 z-20 flex flex-wrap
          items-center justify-between gap-3 rounded-xl border bg-surface px-4 py-3 shadow-[0_10px_30px_rgb(0_0_0/0.28)]
          ${blocker.state === "blocked" ? "bar-nudge border-bronze" : "border-line-strong"}`}>
          <span className="font-medium">
            {role ? "Unsaved changes" : "A new role, not saved yet"}
            {nameMissing ? <span className="ml-2 font-normal text-ink-3">The role needs a name.</span>
              : nodeError ? <span className="ml-2 font-normal text-danger">{nodeError}</span> : null}
          </span>
          <span className="flex gap-2">
            {role ? (
              <Button variant="quiet" onClick={() => setDraft(draftOf(role))}>Reset</Button>
            ) : (
              <Button variant="quiet" onClick={() => void navigate("/manage/roles")}>Cancel</Button>
            )}
            <Button variant="primary" type="submit" pending={save.isPending}>
              {role ? "Save changes" : "Create role"}
            </Button>
          </span>
        </div>
      ) : null}

      <Dialog open={blocker.state === "blocked"} onClose={() => blocker.reset?.()}
        title={`Discard the changes to ${title}?`}
        description="They are not saved yet. Save them first to keep them.">
        <DialogActions>
          <Button variant="quiet" onClick={() => blocker.reset?.()}>Keep editing</Button>
          <Button variant="danger" onClick={() => blocker.proceed?.()}>Discard changes</Button>
        </DialogActions>
      </Dialog>

      {role ? (
        <Dialog open={deleting} onClose={() => setDeleting(false)} title={`Delete the role ${role.name}?`}
          description="Nobody has it any more. Punishments issued under it keep its name in their history.">
          {remove.isError && !isStepUpCancelled(remove.error) ? <ErrorNote error={remove.error} /> : null}
          <DialogActions>
            <Button variant="quiet" onClick={() => setDeleting(false)}>Cancel</Button>
            <Button variant="danger" pending={remove.isPending} onClick={() => remove.mutate(
              { action: (code) => del<Roles>(`/roles/${role.id}`, code), what: `Delete the role ${role.name}` },
              { onSuccess: () => { leaving.current = true; void navigate("/manage/roles", { replace: true }); } },
            )}>Delete role</Button>
          </DialogActions>
        </Dialog>
      ) : null}
    </form>
  );
}

const members = (count: number) => count === 0 ? "nobody has it" : count === 1 ? "1 member" : `${count} members`;

function rankText(role: RoleView, all: RoleView[]) {
  if (role.owner) {
    return "always on top";
  }
  const index = all.indexOf(role);
  return `rank ${index + 1} of ${all.length}`;
}

/** All roles in rank order, to switch between them like tabs; the current one stands out. */
function RoleSwitcher({ roles, current }: { roles: RoleView[]; current: number | null }) {
  const pill = (active: boolean) => `flex items-center gap-1.5 rounded-full border px-3 py-1 text-[0.875rem] font-medium
    no-underline transition-colors ${active ? "border-teal bg-teal-soft text-teal"
    : "border-line text-ink-2 hover:border-line-strong hover:text-ink"}`;
  return (
    <nav aria-label="Roles" className="flex flex-wrap gap-1.5">
      {roles.map((role) => (
        <Link key={role.id} to={`/manage/roles/${role.id}`} className={pill(role.id === current)}
          aria-current={role.id === current ? "page" : undefined}>
          {role.owner ? <Crown aria-hidden className="size-3.5 text-bronze" /> : null}
          {role.name}
        </Link>
      ))}
      <Link to="/manage/roles/new" className={pill(current === null)} aria-current={current === null ? "page" : undefined}>
        <Plus aria-hidden className="size-3.5" /> New role
      </Link>
    </nav>
  );
}

function SearchBox({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  return (
    <label className="relative flex items-center">
      <span className="sr-only">Search permissions</span>
      <Search aria-hidden className="pointer-events-none absolute left-2.5 size-4 text-ink-3" />
      <input type="search" className={`field w-full pl-8 ${value ? "pr-8" : "pr-2"}`} placeholder="Search permissions"
        value={value}
        onChange={(event) => onChange(event.target.value)}
        onKeyDown={(event) => { if (event.key === "Escape") { onChange(""); } }} />
      {value ? (
        <button type="button" aria-label="Clear the search" onClick={() => onChange("")}
          className="absolute right-1.5 rounded p-1 text-ink-3 hover:bg-surface-2 hover:text-ink">
          <CloseIcon aria-hidden className="size-3.5" />
        </button>
      ) : null}
    </label>
  );
}

/**
 * The topics as tabs: a column next to the permissions, a scrolling row on narrow screens. A highlight slides to the
 * chosen one, a count jumps when it changes, and a warning sign marks topics with a destructive permission on.
 */
function TopicList({ topics, current, onChange, count, warn }: {
  topics: string[];
  current: string | null;
  onChange: (topic: string) => void;
  count: (topic: string) => [number, number] | null;
  warn: (topic: string) => boolean;
}) {
  const list = useRef<HTMLDivElement>(null);
  const highlight = useRef<HTMLSpanElement>(null);
  const placed = useRef(false);
  const mounted = useRef(false);
  const prefix = useId();

  // The highlight follows the chosen tab; the first time it appears there without sliding in from the corner.
  useLayoutEffect(() => {
    const container = list.current;
    const marker = highlight.current;
    if (!container || !marker) {
      return undefined;
    }
    const place = () => {
      const index = current === null ? -1 : topics.indexOf(current);
      const tab = index < 0 ? null : container.querySelectorAll<HTMLElement>("[role=tab]")[index];
      if (!tab) {
        marker.style.opacity = "0";
        return;
      }
      if (!placed.current) {
        marker.style.transition = "none";
      }
      marker.style.opacity = "1";
      marker.style.width = `${tab.offsetWidth}px`;
      marker.style.height = `${tab.offsetHeight}px`;
      marker.style.transform = `translate(${tab.offsetLeft}px, ${tab.offsetTop}px)`;
      if (!placed.current) {
        placed.current = true;
        // Read once so the jump lands before the transitions come back.
        void marker.offsetWidth;
        marker.style.transition = "";
      }
    };
    place();
    const resized = new ResizeObserver(place);
    resized.observe(container);
    return () => resized.disconnect();
  }, [current, topics]);
  useEffect(() => {
    mounted.current = true;
  }, []);

  function onKeyDown(event: KeyboardEvent) {
    const index = Math.max(0, topics.indexOf(current ?? topics[0]!));
    const step = event.key === "ArrowDown" || event.key === "ArrowRight" ? 1
      : event.key === "ArrowUp" || event.key === "ArrowLeft" ? -1 : 0;
    const goal = event.key === "Home" ? 0 : event.key === "End" ? topics.length - 1
      : step === 0 ? -1 : (index + step + topics.length) % topics.length;
    if (goal < 0) {
      return;
    }
    event.preventDefault();
    onChange(topics[goal]!);
    list.current?.querySelectorAll<HTMLButtonElement>("[role=tab]")[goal]?.focus();
  }
  return (
    <div ref={list} role="tablist" aria-label="Topics" aria-orientation="vertical" onKeyDown={onKeyDown}
      className="relative -mx-1 flex gap-1 overflow-x-auto px-1 pb-1 [scrollbar-width:none] lg:mx-0 lg:flex-col
        lg:overflow-visible lg:px-0 [&::-webkit-scrollbar]:hidden">
      <span ref={highlight} aria-hidden
        className="topic-indicator pointer-events-none absolute left-0 top-0 rounded-md bg-teal-soft opacity-0" />
      {topics.map((topic) => {
        const selected = topic === current;
        const Icon = topicIcon(topic);
        const counted = count(topic);
        return (
          <button key={topic} type="button" role="tab" id={`${prefix}-${topic}`} aria-selected={selected}
            tabIndex={selected || (current === null && topic === topics[0]) ? 0 : -1} onClick={() => onChange(topic)}
            className={`relative flex shrink-0 items-center gap-2.5 whitespace-nowrap rounded-md px-3 py-2 text-left
              font-medium transition-colors ${selected ? "text-teal" : "text-ink-2 hover:bg-surface-2 hover:text-ink"}`}>
            <Icon aria-hidden className="size-4 shrink-0" />
            <span className="flex-1">{topic}</span>
            {warn(topic) ? (
              <span title="A destructive permission is on" className="pop flex text-bronze">
                <TriangleAlert aria-hidden className="size-3.5" />
                <span className="sr-only">(a destructive permission is on)</span>
              </span>
            ) : null}
            {counted ? (
              <span key={`${counted[0]}`} className={`text-xs tabular-nums ${mounted.current ? "pop" : ""}
                ${selected ? "text-teal" : "text-ink-3"}`} aria-label={`${counted[0]} of ${counted[1]} on`}>
                {counted[0]}/{counted[1]}
              </span>
            ) : null}
          </button>
        );
      })}
    </div>
  );
}

/**
 * One permission: its name and what it allows, a switch, and its rules unfolding underneath while it is on. A
 * destructive one carries a warning sign, switches in bronze and says what to know once it is on.
 */
function PermissionRow({ permission, on, locked, onChange, children }: {
  permission: PermissionView;
  on: boolean;
  locked: boolean;
  onChange: (on: boolean) => void;
  children: ReactNode;
}) {
  const title = PERMISSION_TITLES[permission.key] ?? permission.description;
  const warning = DESTRUCTIVE[permission.key];
  // Counts the switches, so each one lights the row up again.
  const [flash, setFlash] = useState(0);
  const warned = flash > 0 && on && Boolean(warning);
  return (
    <li className="relative border-b border-line py-3.5 last:border-b-0">
      {flash > 0 ? (
        <span key={flash} aria-hidden className={`pointer-events-none absolute -inset-x-3 inset-y-0 rounded-lg
          ${warned ? "row-flash-warn" : "row-flash"}`} />
      ) : null}
      <label className={`relative flex items-start justify-between gap-6 ${locked ? "" : "cursor-pointer"}`}>
        <span className="flex min-w-0 flex-col gap-0.5">
          <span className="flex items-center gap-1.5 font-medium">
            {title}
            {warning ? (
              <>
                <TriangleAlert key={warned ? `warn-${flash}` : "still"} aria-hidden
                  className={`size-4 shrink-0 text-bronze ${warned ? "warn-wiggle" : ""}`} />
                <span className="sr-only">(destructive)</span>
              </>
            ) : null}
          </span>
          <span className="text-[0.875rem] text-ink-2">{permission.description}</span>
          <code className="w-fit text-xs text-ink-3">
            {permission.key}{permission.assignable ? "" : " · only Manager"}
          </code>
        </span>
        <input type="checkbox" role="switch" className="peer sr-only" checked={on} disabled={locked}
          onChange={(event) => {
            setFlash((count) => count + 1);
            onChange(event.target.checked);
          }} />
        <span aria-hidden className={`switch mt-0.5 peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2
          peer-focus-visible:outline-[var(--focus)] ${warning ? "switch-warn" : ""} ${on ? "switch-on" : ""}
          ${locked ? "opacity-60" : ""}`}>
          <span className="switch-knob" />
        </span>
      </label>
      {warning ? (
        <Unfold open={(on && !locked) || !permission.assignable}>
          <p role="note" className="relative mt-2.5 flex items-start gap-2 rounded-md border border-bronze/40
            bg-bronze-soft/60 px-3 py-2 text-[0.8125rem] text-ink">
            <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0 text-bronze" />
            <span><span className="font-semibold text-bronze">Destructive. </span>{warning}</span>
          </p>
        </Unfold>
      ) : null}
      {children != null ? (
        <Unfold open={on}>
          <div className="relative mt-3 flex flex-col gap-4 border-l-2 border-teal/50 py-1 pl-4">{children}</div>
        </Unfold>
      ) : null}
    </li>
  );
}

/** Name and node of the role, where a new one copies its start from, and deleting it. */
function General({ role, roles, draft, setDraft, nodeError, suggested, onDelete }: {
  role: RoleView | null;
  roles: Roles;
  draft: Draft;
  setDraft: (update: (current: Draft) => Draft) => void;
  nodeError: string | null;
  suggested: string;
  onDelete: () => void;
}) {
  const owner = role?.owner ?? false;
  const nodesActive = roles.source === "NODES";
  return (
    <div className="flex max-w-xl flex-col gap-5">
      <Field label="Name">
        <Input name="role-name" value={draft.name} maxLength={32} autoComplete="off" required disabled={owner}
          autoFocus={!role} onChange={(event) => {
            const name = event.target.value;
            setDraft((current) => ({ ...current, name }));
          }} />
      </Field>
      {owner ? null : (
        <Field label="Permission node" error={nodeError}
          hint={nodesActive ? "Give this node to the role's members with your permission plugin on the proxy."
            : undefined}>
          <span className={`field flex items-center gap-0 p-0 focus-within:outline-2 ${nodesActive ? ""
            : "bg-surface-2 text-ink-2"}`}>
            <span className="select-none py-2 pl-3 font-mono text-[0.875rem] text-ink-3" aria-hidden>
              {roles.nodePrefix}
            </span>
            <Input name="role-node" value={draft.node} placeholder={suggested || "moderator"} maxLength={32}
              autoComplete="off" spellCheck={false} aria-label={`Permission node after ${roles.nodePrefix}`}
              className="border-0 bg-transparent pl-0 font-mono shadow-none focus:outline-none"
              onChange={(event) => {
                const node = event.target.value.toLowerCase().replace(/[^a-z0-9_-]/g, "");
                setDraft((current) => ({ ...current, node }));
              }} />
          </span>
        </Field>
      )}
      {owner || nodesActive ? null : (
        <p className="-mt-3 flex items-start gap-2 text-[0.8125rem] text-bronze">
          <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
          Roles are given out in the Console right now, so this node is not checked. It takes effect once roles come
          from permission nodes.
        </p>
      )}
      {role ? null : (
        <Field label="Start from" hint="Copies the permissions and rules of another role; change them after.">
          <Select defaultValue="" onChange={(event) => {
            const template = roles.roles.find((other) => other.id === Number(event.target.value));
            setDraft((current) => ({
              ...current,
              permissions: new Set((template?.permissions ?? []).filter((key) =>
                roles.permissions.find((permission) => permission.key === key)?.assignable)),
              rules: template && !template.owner ? template.rules : DEFAULT_RULES,
              secondApproval: template?.secondApproval ?? true,
            }));
          }}>
            <option value="">Nothing</option>
            {roles.roles.filter((other) => !other.owner).map((other) => (
              <option key={other.id} value={other.id}>{other.name}</option>
            ))}
          </Select>
        </Field>
      )}
      {role && !owner ? (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-line px-4 py-3">
          <span className="flex flex-col">
            <span className="font-medium">Delete role</span>
            <span className="text-[0.8125rem] text-ink-3">
              {role.members > 0 ? "Give its members another role first, under Staff." : "Nobody has it, so it can go."}
            </span>
          </span>
          <Button variant="secondary" icon={<Trash2 aria-hidden className="size-4" />} disabled={role.members > 0}
            onClick={onDelete}>Delete</Button>
        </div>
      ) : null}
    </div>
  );
}
