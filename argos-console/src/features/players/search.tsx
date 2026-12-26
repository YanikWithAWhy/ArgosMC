import { Link, useSearchParams } from "react-router";
import type { PlayerRow } from "../../core/contract";
import { search } from "../../core/http";
import { useCore } from "../../core/query";
import { Ago } from "../../core/time";
import { platformName } from "../../core/words";
import { Page, Panel, Row, Table, Tag } from "../../kit/data";
import { SearchInput } from "../../kit/field";
import { Online, PlayerLink } from "../../kit/marks";
import { Empty, Loaded } from "../../kit/state";

export function Players() {
  const [params, setParams] = useSearchParams();
  const q = params.get("q") ?? "";
  const query = useCore<PlayerRow[]>(`/players${search({ q })}`, { keep: true, every: 30 });
  return (
    <Page title="Players" tab="Players">
      <div className="filters">
        <SearchInput label="Search players" placeholder="Name, earlier name or UUID" value={q}
          onChange={(next) => setParams(next ? { q: next } : {}, { replace: true, preventScrollReset: true })} />
        <span className="muted small">{q ? null : "The players seen last"}</span>
      </div>
      <Panel flush>
        <Loaded query={query} lines={10}>
          {(rows) => rows.length ? (
            <Table label="Players" head={[
              { key: "name", label: "Name" }, { key: "platform", label: "Plays on" }, { key: "state", label: "State" }, { key: "seen", label: "Last seen", className: "num" },
            ]}>
              {rows.map((row) => (
                <Row key={row.id}>
                  <td><span className="row"><PlayerLink person={row} /><Online online={row.online} /></span></td>
                  <td className="soft">{platformName(row.platform)}</td>
                  <td>
                    <span className="line">
                      {row.banned ? <Tag tone="critical">Banned</Tag> : null}
                      {row.openCaseId ? <Link to={`/cases/${row.openCaseId}`}>Case #{row.openCaseId}</Link> : null}
                    </span>
                  </td>
                  <td className="num soft">{row.online ? "now" : <Ago at={row.lastSeen} />}</td>
                </Row>
              ))}
            </Table>
          ) : <Empty title="No player found">Argos knows players who joined since it was set up. Check the spelling, or search by UUID.</Empty>}
        </Loaded>
      </Panel>
    </Page>
  );
}
