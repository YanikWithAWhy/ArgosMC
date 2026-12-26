import { useInfiniteQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import type { Reason, Rule, RuleHits } from "../../core/contract";
import { read, search } from "../../core/http";
import { keyOf, useCore } from "../../core/query";
import { When } from "../../core/time";
import { Button } from "../../kit/button";
import { Row, Table, Tag } from "../../kit/data";
import { Choice } from "../../kit/field";
import { PlayerLink } from "../../kit/marks";
import { Empty, Failure, Waiting } from "../../kit/state";
import { actionText, capital, triggerName } from "./model";

const ANY = "any";

/** What the rules caught, and what they did or, in test mode, would have done. */
export function Hits({ rules, only }: { rules?: Rule[]; only?: number }) {
  const [picked, setPicked] = useState(ANY);
  const rule = only ?? (picked === ANY ? null : picked);
  const path = `/panoptes/hits${search({ rule })}`;
  const catalog = useCore<Reason[]>("/catalog", { fresh: 300 });
  const query = useInfiniteQuery({
    queryKey: keyOf(path),
    queryFn: ({ pageParam }) => read<RuleHits>(`/panoptes/hits${search({ rule, before: pageParam })}`),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next,
    refetchInterval: 15_000,
  });
  const hits = query.data?.pages.flatMap((page) => page.hits) ?? [];
  return (
    <div className="stack gap-4 bleed">
      {rules ? <div className="filters"><Choice label="Rule" prefix="Rule" value={picked} onChange={setPicked} options={[{ value: ANY, label: "Any" }, ...rules.map(({ id, name }) => ({ value: String(id), label: name }))]} /></div> : null}
      {query.isPending ? <Waiting lines={6} /> : query.isError ? <Failure error={query.error} retry={() => void query.refetch()} /> : hits.length ? (
        <>
          <Table label="Hits" head={[{ key: "at", label: "When" }, { key: "player", label: "Player" }, ...(only ? [] : [{ key: "rule", label: "Rule" }]), { key: "text", label: "What" }, { key: "did", label: "Done" }]}>
            {hits.map((hit) => (
              <Row key={hit.id}>
                <td className="nowrap"><When at={hit.at} />{hit.server ? <div className="small muted">{hit.server}</div> : null}</td>
                <td><PlayerLink person={hit.player} /></td>
                {only ? null : <td>{hit.ruleId ? <Link to={`/manage/panoptes/rules/${hit.ruleId}`}>{hit.rule}</Link> : <span className="muted">{hit.rule}, deleted</span>}</td>}
                <td className="hit-text">{hit.text ? <span className="break">{hit.text}</span> : null}<div className="small muted">{triggerName(hit.trigger)}{hit.detail ? `: ${hit.detail}` : ""}</div></td>
                <td>{hit.testMode ? <Tag tone="medium">Test, nothing done</Tag> : null}<div className={hit.testMode ? "muted" : undefined}>{capital(hit.actions.map((action) => actionText(action, catalog.data)).join(", ") || "nothing")}</div>
                  {hit.caseId ? <Link to={`/cases/${hit.caseId}`}>Case #{hit.caseId}</Link> : null}</td>
              </Row>
            ))}
          </Table>
          {query.hasNextPage ? <div><Button busy={query.isFetchingNextPage} onClick={() => void query.fetchNextPage()}>Show older</Button></div> : null}
        </>
      ) : <Empty title="No hits yet">{only ? "This rule has not matched anything so far." : "As soon as a rule matches, it is listed here."}</Empty>}
    </div>
  );
}
