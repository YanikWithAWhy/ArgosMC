import { Link } from "react-router";
import type { Dashboard } from "../core/contract";
import { useCore } from "../core/query";
import { useSession } from "../core/session";
import { PRIORITIES, PRIORITY, plural } from "../core/words";
import { ButtonLink } from "../kit/button";
import { Fact, Facts, Page, Panel } from "../kit/data";
import { Count, m, settle } from "../kit/motion";
import { Empty, Loaded } from "../kit/state";
import { CaseTable } from "./cases/table";
import { SetupLeft } from "./onboarding/hint";

/** What needs someone now: how the queue looks, its most urgent cases, and whether the network is well. */
export function Overview() {
  const dashboard = useCore<Dashboard>("/dashboard", { every: 10 });
  const { may } = useSession();
  return (
    <Page title="Overview" tab="Overview">
      <SetupLeft />
      <Loaded query={dashboard} lines={8}>
        {(data) => (
          <div className="overview">
            <Panel title={plural(data.openCases, "open case")}
              actions={<ButtonLink small to="/cases">Open the queue</ButtonLink>}>
              <Load data={data} />
              <ul className="overview-links">
                <li><Link to="/cases?view=unassigned"><Count value={data.unassigned} /> without anyone on them</Link></li>
                <li><Link to="/cases?view=mine"><Count value={data.mine} /> of yours</Link></li>
                <li><Link to="/punishments?type=SECURITY_BAN"><Count value={data.securityBans} /> security {data.securityBans === 1 ? "ban" : "bans"} to review</Link></li>
              </ul>
            </Panel>
            <Panel title="Network" actions={may("status.view") ? <ButtonLink small to="/manage/status">Status</ButtonLink> : null}>
              <Facts>
                <Fact label="Players online"><Count value={data.playersOnline} /></Fact>
                <Fact label="Servers">
                  <span className={data.serversConnected < data.serversTotal ? "tone-high strong" : undefined}>
                    {data.serversConnected} of {data.serversTotal} connected
                  </span>
                </Fact>
                <Fact label="Reports"><Count value={data.reportsToday} /> in the last 24 hours</Fact>
                <Fact label="Flags"><Count value={data.flagsLastHour} /> in the last hour</Fact>
                {data.pendingAccess !== null ? (
                  <Fact label="Access">
                    {data.pendingAccess > 0
                      ? <Link to="/manage/staff">{plural(data.pendingAccess, "request")} waiting</Link>
                      : "No requests waiting"}
                  </Fact>
                ) : null}
              </Facts>
            </Panel>
            <Panel title="Most urgent" flush className="overview-cases">
              {data.topCases.length ? <CaseTable rows={data.topCases} brief /> : (
                <Empty title="Nothing is waiting">New reports and anticheat flags open cases by themselves and show up here.</Empty>
              )}
            </Panel>
          </div>
        )}
      </Loaded>
    </Page>
  );
}

/** The queue as one bar: how much of it is critical is seen before any number is read. */
function Load({ data }: { data: Dashboard }) {
  const total = Math.max(1, PRIORITIES.reduce((sum, one) => sum + (data.byPriority[one] ?? 0), 0));
  return (
    <div className="load">
      <div className="load-bar" aria-hidden>
        {PRIORITIES.map((one) => {
          const count = data.byPriority[one] ?? 0;
          return count > 0 ? (
            <m.span key={one} layout className={`load-part load-${PRIORITY[one].tone}`} style={{ flexGrow: count / total }} transition={settle} />
          ) : null;
        })}
      </div>
      <ul className="load-key">
        {PRIORITIES.map((one) => (
          <li key={one}>
            <Link to={`/cases?priority=${one}`} className={`load-entry ${data.byPriority[one] ? `tone-${PRIORITY[one].tone}` : "muted"}`}>
              <span className="load-count"><Count value={data.byPriority[one] ?? 0} /></span>
              <span className="soft">{PRIORITY[one].label}</span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  );
}
