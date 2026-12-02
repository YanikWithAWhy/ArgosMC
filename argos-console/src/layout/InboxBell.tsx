import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Bell, CheckCheck, FileWarning, Gavel, MessageSquareText, RotateCcw, Scale, Settings, ShieldAlert, ShieldCheck, ShieldX,
  UserRoundPlus, UserRoundX, Waves, type LucideIcon,
} from "lucide-react";
import { useEffect, useRef } from "react";
import { Link, useLocation, useNavigate } from "react-router";
import { get, post } from "../api/client";
import { When } from "../ui/bits";

interface InboxItem {
  id: number;
  kind: string;
  caseId: number | null;
  actor: string | null;
  actorName: string | null;
  text: string;
  link: string | null;
  createdAt: string;
  read: boolean;
}

interface InboxPage {
  items: InboxItem[];
  unread: number;
  next: number | null;
}

const UNREAD_KEY = ["inbox", "unread"] as const;
const LIST_KEY = ["inbox", "list"] as const;

/** An icon for each kind of news; unknown kinds get the bell. */
const ICONS: Record<string, LucideIcon> = {
  assigned: UserRoundPlus,
  taken_over: UserRoundX,
  report: FileWarning,
  note: MessageSquareText,
  verdict: Gavel,
  reopened: RotateCcw,
  approval: ShieldAlert,
  approved: ShieldCheck,
  declined: ShieldX,
  wave: Waves,
  appeal: Scale,
  access: UserRoundPlus,
};

/**
 * The bell in the bar: news about one's own cases, the cases one follows, and what waits for one, such as a verdict
 * to review. The count is asked for every half minute; the list only when the bell is opened.
 */
export function InboxBell() {
  const client = useQueryClient();
  const navigate = useNavigate();
  const location = useLocation();
  const menu = useRef<HTMLDetailsElement>(null);
  const unread = useQuery({ queryKey: UNREAD_KEY, queryFn: () => get<{ unread: number }>("/inbox/unread"),
    refetchInterval: 30_000 });
  const list = useQuery({ queryKey: LIST_KEY, queryFn: () => get<InboxPage>("/inbox"), enabled: false });
  const read = useMutation({
    mutationFn: (ids: number[] | null) => post<{ unread: number }>("/inbox/read", ids ? { ids } : {}),
    onSuccess: (result) => {
      client.setQueryData(UNREAD_KEY, result);
      void list.refetch();
    },
  });
  const count = unread.data?.unread ?? 0;

  // Closes after a click on news, and when clicking anywhere else.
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

  function open(item: InboxItem) {
    if (!item.read) {
      read.mutate([item.id]);
    }
    if (item.link) {
      void navigate(item.link);
    }
  }

  return (
    <details ref={menu} className="relative"
      onToggle={(event) => {
        if ((event.currentTarget as HTMLDetailsElement).open) {
          void list.refetch();
          void unread.refetch();
        }
      }}>
      <summary aria-label={count > 0 ? `News, ${count} unread` : "News"}
        className="relative flex list-none items-center rounded-md p-1.5 text-ink-2 hover:bg-surface-2 hover:text-ink
          [&::-webkit-details-marker]:hidden">
        <Bell aria-hidden className="size-5" />
        {count > 0 ? (
          <span aria-hidden className="absolute -right-0.5 -top-0.5 grid min-w-[1.1rem] place-items-center rounded-full
            bg-p1 px-1 text-[0.6875rem] font-semibold leading-[1.1rem] text-surface">
            {count > 9 ? "9+" : count}
          </span>
        ) : null}
      </summary>
      <div className="absolute right-0 top-full z-40 mt-1 flex max-h-[70vh] w-[min(24rem,calc(100vw-2rem))] flex-col
        rounded-lg border border-line bg-surface shadow-[0_12px_32px_-16px_rgb(6_25_31/0.4)]">
        <div className="flex items-center justify-between gap-3 border-b border-line px-3 py-2">
          <span className="font-semibold">News</span>
          <span className="flex items-center gap-3">
            {count > 0 ? (
              <button type="button" className="flex items-center gap-1.5 text-[0.8125rem] text-teal hover:underline"
                onClick={() => read.mutate(null)}>
                <CheckCheck aria-hidden className="size-4" /> Mark all as read
              </button>
            ) : null}
            <Link to="/news" aria-label="Notification settings" title="Notification settings"
              className="rounded p-0.5 text-ink-3 hover:bg-surface-2 hover:text-ink">
              <Settings aria-hidden className="size-4" />
            </Link>
          </span>
        </div>
        <div className="overflow-y-auto">
          {list.isPending && list.fetchStatus !== "idle" ? (
            <p className="px-3 py-4 text-[0.875rem] text-ink-3">Loading…</p>
          ) : (list.data?.items.length ?? 0) === 0 ? (
            <p className="px-3 py-4 text-[0.875rem] text-ink-2">
              Nothing new. Here you hear about your cases, the cases you follow, and what waits for you.
            </p>
          ) : (
            <ul className="m-0 flex list-none flex-col p-0">
              {list.data!.items.map((item) => {
                const Icon = ICONS[item.kind] ?? Bell;
                return (
                  <li key={item.id}>
                    <button type="button" onClick={() => open(item)}
                      className={`flex w-full items-start gap-2.5 px-3 py-2.5 text-left hover:bg-surface-2
                        ${item.read ? "text-ink-2" : ""}`}>
                      <Icon aria-hidden className={`mt-0.5 size-4 shrink-0 ${item.read ? "text-ink-3" : "text-teal"}`} />
                      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                        <span className={`break-words text-[0.875rem] ${item.read ? "" : "font-medium"}`}>{item.text}</span>
                        <span className="text-xs text-ink-3"><When at={item.createdAt} /></span>
                      </span>
                      {item.read ? null : <span aria-label="Unread" className="mt-1.5 size-2 shrink-0 rounded-full bg-teal" />}
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </div>
      </div>
    </details>
  );
}
