import { ArrowDown, ArrowUp, ChevronRight, Plus } from "lucide-react";
import { Link, useSearchParams } from "react-router";
import type { Panoptes, Reason, Rule } from "../../core/contract";
import { change, send } from "../../core/http";
import { keyOf, queries, useAction, useCore } from "../../core/query";
import { ButtonLink, IconButton } from "../../kit/button";
import { Page, Panel, Tag } from "../../kit/data";
import { Toggle } from "../../kit/field";
import { m, settle } from "../../kit/motion";
import { Empty, Loaded } from "../../kit/state";
import { Tabs } from "../../kit/tabs";
import { Hits } from "./hits";
import { Lists } from "./lists";
import { triggerNames } from "./model";
import { RuleTree } from "./tree";

type View = "rules" | "hits" | "lists";

/** The Core answers every change with the whole of Panoptes, so the pages never have to ask again. */
export const keep = (next: Panoptes) => queries.setQueryData(keyOf("/panoptes"), next);

export function PanoptesPage() {
  const query = useCore<Panoptes>("/panoptes");
  const [params, setParams] = useSearchParams();
  const view = (["rules", "hits", "lists"] as const).find((one) => one === params.get("view")) ?? "rules";
  return (
    <Page title="Panoptes rules" tab="Panoptes" about="Rules watch chat and game on every server and act at once, before staff has to."
      actions={query.data?.mayManage ? <ButtonLink tone="primary" icon={Plus} to="/manage/panoptes/rules/new">Add rule</ButtonLink> : null}>
      <Panel>
        <Loaded query={query} lines={8}>
          {(data) => (
            <Tabs<View> label="Panoptes" value={view} onChange={(next) => setParams(next === "rules" ? {} : { view: next }, { replace: true, preventScrollReset: true })}
              tabs={[{ value: "rules", label: "Rules", count: data.rules.length }, { value: "hits", label: "Hits" }, { value: "lists", label: "Word lists", count: data.lists.filter(({ enabled }) => enabled).length }]}>
              {view === "rules" ? <RuleList data={data} /> : view === "hits" ? <Hits rules={data.rules} /> : <Lists lists={data.lists} mayManage={data.mayManage} />}
            </Tabs>
          )}
        </Loaded>
      </Panel>
    </Page>
  );
}

function RuleList({ data: { rules, mayManage } }: { data: Panoptes }) {
  const catalog = useCore<Reason[]>("/catalog", { fresh: 300 });
  const flip = useAction(({ rule, enabled }: { rule: Rule; enabled: boolean }) => {
    const { name, triggers, blocks, testMode } = rule;
    return change<Panoptes>(`/panoptes/rules/${rule.id}`, { name, triggers, blocks, testMode, enabled });
  }, { done: (_, { rule, enabled }) => `${rule.name} is ${enabled ? "on" : "off"}`, then: keep });
  const shift = useAction(({ id, up }: { id: number; up: boolean }) => send<Panoptes>(`/panoptes/rules/${id}/move?up=${up}`), { then: keep });
  if (!rules.length) {
    return (
      <Empty title="No rule yet" action={mayManage ? <ButtonLink icon={Plus} to="/manage/panoptes/rules/new">Add rule</ButtonLink> : null}>
        A first one could block messages with words from the word lists. New rules start in test mode and only record what they would do.
      </Empty>
    );
  }
  return (
    <div className="stack gap-2">
      <p className="muted">They run from top to bottom. When several act on the same text, the strictest counts.</p>
      <ol className="entries">
        {rules.map((rule, index) => (
          <m.li key={rule.id} layout="position" transition={settle} className="entry entry-link" data-off={!rule.enabled || undefined}>
            {mayManage ? <Toggle checked={rule.enabled} disabled={flip.isPending && flip.variables.rule.id === rule.id} onChange={(enabled) => flip.mutate({ rule, enabled })} label={<span className="sr-only">{rule.name} is on</span>} /> : null}
            <div className="entry-main entry-cover">
              <div className="grow">
                <p className="line"><Link to={`/manage/panoptes/rules/${rule.id}`} className="strong">{rule.name}</Link>{rule.testMode ? <Tag tone="medium">Test mode</Tag> : null}{rule.enabled ? null : <Tag>Off</Tag>}</p>
                <p className="small muted">{triggerNames(rule.triggers)}</p>
                <RuleTree blocks={rule.blocks} reasons={catalog.data} />
              </div>
              <ChevronRight size={16} className="muted" aria-hidden />
            </div>
            {mayManage ? (
              <span className="row gap-1 entry-move">
                <IconButton label={`Move ${rule.name} up`} icon={ArrowUp} disabled={index === 0 || shift.isPending} onClick={() => shift.mutate({ id: rule.id, up: true })} />
                <IconButton label={`Move ${rule.name} down`} icon={ArrowDown} disabled={index === rules.length - 1 || shift.isPending} onClick={() => shift.mutate({ id: rule.id, up: false })} />
              </span>
            ) : null}
          </m.li>
        ))}
      </ol>
    </div>
  );
}
