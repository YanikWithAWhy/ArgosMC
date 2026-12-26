import { BellOff } from "lucide-react";
import { Link } from "react-router";
import type { FollowedCase, Permission } from "../../core/contract";
import { change, remove } from "../../core/http";
import { queries, keyOf, useAction, useCore } from "../../core/query";
import { useSession } from "../../core/session";
import { Ago } from "../../core/time";
import { CASE_STATUS, sentence } from "../../core/words";
import { Button } from "../../kit/button";
import { Panel, Tag } from "../../kit/data";
import { Toggle } from "../../kit/field";
import { AnimatePresence, m, settle } from "../../kit/motion";
import { Loaded } from "../../kit/state";
import { AccountFrame } from "./account";

interface Settings { topics: string[]; muted: string[] }

const GROUPS: { title: string; needs?: Permission; topics: [string, string][] }[] = [
  { title: "Your cases", topics: [["own.report", "A new report comes in"], ["own.note", "Someone writes a note"], ["own.verdict", "Someone else decides it"], ["own.reopened", "It is opened again"], ["case.assigned", "Someone hands you a case"], ["case.taken_over", "Someone takes one of your cases"]] },
  { title: "Cases you follow", topics: [["followed.report", "A new report comes in"], ["followed.note", "Someone writes a note"], ["followed.verdict", "It is decided"], ["followed.reopened", "It is opened again"]] },
  { title: "Approvals and ban waves", topics: [["review.request", "A permanent ban needs a second person"], ["review.answer", "Someone answers your request for approval"], ["wave.done", "A ban wave carried out your verdicts"]] },
  { title: "Appeals", needs: "appeals.decide", topics: [["appeal.new", "A player writes an appeal"]] },
  { title: "Team", needs: "staff.manage", topics: [["access.request", "Someone wants into the Console or got a higher role"]] },
];

export function News() {
  const { may } = useSession();
  const query = useCore<Settings>("/inbox/settings");
  const following = useCore<FollowedCase[]>("/inbox/following");
  const save = useAction((muted: string[]) => change<Settings>("/inbox/settings", { muted }), {
    then: (next) => queries.setQueryData(keyOf("/inbox/settings"), next),
    failed: () => { void query.refetch(); return false; },
  });
  const stop = useAction((one: FollowedCase) => remove(`/cases/${one.caseId}/follow`), { done: "You no longer follow this case", refresh: ["/inbox", "/cases"] });
  return (
    <AccountFrame title="Messages" about="What lands in your inbox, behind the bell at the top.">
      <Loaded query={query} lines={9}>
        {({ topics, muted }) => {
          const put = (which: string[], on: boolean) => {
            const rest = muted.filter((one) => !which.includes(one));
            const next = on ? rest : [...rest, ...which];
            queries.setQueryData(keyOf("/inbox/settings"), { topics, muted: next });
            save.mutate(next);
          };
          const known = new Set(GROUPS.flatMap((group) => group.topics.map(([topic]) => topic)));
          const other = topics.filter((topic) => !known.has(topic));
          const groups = [...GROUPS, ...(other.length ? [{ title: "Other", topics: other.map((topic) => [topic, sentence(topic.replace(".", " "))] as [string, string]) }] : [])];
          return (
            <div className="stack gap-4">
              {groups.filter((group) => !("needs" in group) || !group.needs || may(group.needs)).map((group) => {
                const sent = group.topics.filter(([topic]) => topics.includes(topic));
                const some = sent.some(([topic]) => !muted.includes(topic));
                return (
                  <Panel key={group.title} title={group.title} actions={sent.length > 1 ? (
                    <Button small tone="quiet" onClick={() => put(sent.map(([topic]) => topic), !some)}>{some ? "All off" : "All on"}</Button>
                  ) : null}>
                    <div className="stack gap-3">
                      {sent.map(([topic, label]) => (
                        <Toggle key={topic} checked={!muted.includes(topic)} onChange={(on) => put([topic], on)} label={label} />
                      ))}
                    </div>
                  </Panel>
                );
              })}
            </div>
          );
        }}
      </Loaded>
      <Panel title="Cases you follow">
        <Loaded query={following} lines={2}>
          {(list) => list.length ? (
            <ul className="pick-list">
              <AnimatePresence initial={false}>
                {list.map((one) => (
                  <m.li key={one.caseId} layout="position" exit={{ opacity: 0 }} transition={settle} className="row pick-row">
                    <span className="grow"><Link to={`/cases/${one.caseId}`} className="name">#{one.caseId} {one.player}</Link> <Tag>{CASE_STATUS[one.status]}</Tag><span className="small muted pick-detail">Since <Ago at={one.since} /></span></span>
                    <Button small icon={BellOff} busy={stop.isPending && stop.variables.caseId === one.caseId} onClick={() => stop.mutate(one)}>Stop following</Button>
                  </m.li>
                ))}
              </AnimatePresence>
            </ul>
          ) : <p className="muted">None. Press the bell on a case to follow it.</p>}
        </Loaded>
      </Panel>
    </AccountFrame>
  );
}
