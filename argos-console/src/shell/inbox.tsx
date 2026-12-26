import { useInfiniteQuery } from "@tanstack/react-query";
import { Bell, CheckCheck, Settings2 } from "lucide-react";
import { useState } from "react";
import { Link, useNavigate } from "react-router";
import type { InboxItem, InboxPage } from "../core/contract";
import { read, search, send } from "../core/http";
import { useAction, useCore } from "../core/query";
import { Ago } from "../core/time";
import { Button } from "../kit/button";
import { AnimatePresence, m, move } from "../kit/motion";
import { Popover } from "../kit/overlay";
import { Empty, Failure, Waiting } from "../kit/state";

export function Inbox() {
  const [open, setOpen] = useState(false);
  const { data } = useCore<{ unread: number }>("/inbox/unread", { every: 20 });
  const unread = data?.unread ?? 0;
  return (
    <Popover title="Messages" open={open} onOpenChange={setOpen} trigger={(
      <button type="button" className="icon-btn bell" aria-label={unread ? `Messages, ${unread} unread` : "Messages"}>
        <Bell size={18} aria-hidden />
        <AnimatePresence>
          {unread > 0 ? (
            <m.span key="unread" className="bell-count" initial={{ scale: 0.5, opacity: 0 }} animate={{ scale: 1, opacity: 1 }}
              exit={{ scale: 0.5, opacity: 0 }} transition={move} aria-hidden>
              {unread > 99 ? "99+" : unread}
            </m.span>
          ) : null}
        </AnimatePresence>
      </button>
    )}>
      <Messages unread={unread} close={() => setOpen(false)} />
    </Popover>
  );
}

function Messages({ unread, close }: { unread: number; close: () => void }) {
  const navigate = useNavigate();
  const pages = useInfiniteQuery({
    queryKey: ["inbox", "list"],
    queryFn: ({ pageParam }) => read<InboxPage>(`/inbox${search({ before: pageParam })}`),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
  });
  const markRead = useAction((ids: number[] | null) => send("/inbox/read", { ids }), { refresh: ["/inbox"] });
  const items = pages.data?.pages.flatMap((page) => page.items) ?? [];
  const pick = (item: InboxItem) => {
    if (!item.read) {
      markRead.mutate([item.id]);
    }
    close();
    void navigate(item.link);
  };
  return (
    <div className="inbox">
      <header className="inbox-top">
        <h2 className="strong grow">Messages</h2>
        <Button small tone="quiet" icon={CheckCheck} disabled={unread === 0} busy={markRead.isPending} onClick={() => markRead.mutate(null)}>
          Mark all read
        </Button>
        <Link to="/account/news" className="icon-btn" aria-label="Choose what you hear about" onClick={close}><Settings2 size={17} aria-hidden /></Link>
      </header>
      <div className="inbox-list">
        {pages.isPending ? <Waiting lines={4} /> : null}
        {pages.isError ? <Failure error={pages.error} retry={() => void pages.refetch()} /> : null}
        {pages.isSuccess && items.length === 0 ? (
          <Empty title="No messages">Reports, verdicts and approvals on your cases show up here.</Empty>
        ) : null}
        <ul>
          {items.map((item) => (
            <li key={item.id}>
              <button type="button" className="inbox-item" data-unread={!item.read || undefined} onClick={() => pick(item)}>
                <span className="inbox-dot" aria-hidden />
                <span className="grow">
                  <span>{item.read ? null : <span className="sr-only">Unread: </span>}{item.text}</span>
                  <span className="small muted"><Ago at={item.createdAt} /></span>
                </span>
              </button>
            </li>
          ))}
        </ul>
        {pages.hasNextPage ? (
          <div className="inbox-more">
            <Button small busy={pages.isFetchingNextPage} onClick={() => void pages.fetchNextPage()}>Show older</Button>
          </div>
        ) : null}
      </div>
    </div>
  );
}

