import type { ReactNode } from "react";
import { CircleCheck } from "lucide-react";
import type { SystemStatus } from "../core/contract";
import { useCore } from "../core/query";
import { Ago, When, dateOnly, exactTime, span } from "../core/time";
import { plural, serverRole } from "../core/words";
import { ButtonLink } from "../kit/button";
import { Fact, Facts, Page, Panel, Table, Tag } from "../kit/data";
import { useSession } from "../core/session";
import { Linked } from "../kit/marks";
import { m } from "../kit/motion";
import { Empty, Loaded, Note } from "../kit/state";
import { Connection } from "./servers";

const size = (bytes: number) => bytes >= 1024 ** 3 ? `${(bytes / 1024 ** 3).toFixed(1)} GB` : `${Math.round(bytes / 1024 ** 2)} MB`;

export function Status() {
  const query = useCore<SystemStatus>("/status", { every: 10 });
  const { may } = useSession();
  return (
    <Page title="Status" tab="Status" about="Whether Argos itself is well, and what to do if it is not."
      actions={may("servers.manage") ? <ButtonLink to="/manage/servers">Servers and tokens</ButtonLink> : null}>
      <Loaded query={query} lines={12}>
        {({ core, database, servers, eventsPerMinute, notices, problems }) => (
          <div className="stack gap-4">
            {notices.length ? notices.map((notice) => <Note key={notice.text} tone={notice.level === "error" ? "critical" : "high"}>{notice.text}</Note>)
              : <Note tone="good" icon={CircleCheck}>Everything runs as it should.</Note>}
            <div className="halves">
              <Panel title="Core">
                <Facts>
                  <Fact label="Version">{core.version}</Fact>
                  <Fact label="Running since"><When at={core.startedAt} /> <span className="muted">({span((Date.now() - Date.parse(core.startedAt)) / 1000)})</span></Fact>
                  <Fact label="Memory"><Meter share={core.memoryUsed / core.memoryMax}>{size(core.memoryUsed)} of {size(core.memoryMax)}</Meter></Fact>
                  <Fact label="Processor">{core.cpuLoad === null ? "Unknown" : <Meter share={core.cpuLoad}>{Math.round(core.cpuLoad * 100)}% of {plural(core.processors, "core")}</Meter>}</Fact>
                  <Fact label="Java">{core.java}, {plural(core.threads, "thread")}</Fact>
                  <Fact label="Address">{core.publicUrl}</Fact>
                  <Fact label="Appeals">{core.appeals ? "On" : "Off"}</Fact>
                  <Fact label="GeoIP">
                    {core.geoIp.databases.length ? core.geoIp.databases.map(({ type, builtAt }) => `${type} from ${dateOnly(builtAt)}`).join(", ") : core.geoIp.downloads ? "Not loaded yet" : "Not set up"}
                    {core.geoIp.error ? <div className="tone-critical small">{core.geoIp.error}</div> : null}
                  </Fact>
                </Facts>
              </Panel>
              <Panel title="Database">
                <Facts>
                  <Fact label="State">{database.reachable ? <span className="tone-good strong">Reachable</span> : <span className="tone-critical strong">Not reachable</span>}</Fact>
                  <Fact label="Answers in">{database.latencyMillis} ms</Fact>
                  {database.version ? <Fact label="Version">{database.version}</Fact> : null}
                  {database.sizeBytes === null ? null : <Fact label="Size">{size(database.sizeBytes)}</Fact>}
                  {database.migration ? <Fact label="Migration">{database.migration}</Fact> : null}
                  {database.pool ? <Fact label="Connections">{database.pool.active} in use, {database.pool.idle} idle{database.pool.waiting ? <span className="tone-high strong">, {database.pool.waiting} waiting</span> : null}</Fact> : null}
                </Facts>
              </Panel>
            </div>
            <Panel title="Events per minute" actions={<span className="muted small">Last hour, all servers</span>}>
              <Minutes values={eventsPerMinute} label="All servers" tall />
            </Panel>
            <Panel title="Servers" flush>
              {servers.length ? (
                <Table label="Servers" head={[{ key: "name", label: "Name" }, { key: "state", label: "Connection" }, { key: "runs", label: "Runs" }, { key: "event", label: "Last event" }, { key: "events", label: "Events in the last hour" }]}>
                  {servers.map((server) => (
                    <tr key={server.id}>
                      <td><span className="strong">{server.name}</span><div className="small muted">{serverRole(server.role)}</div></td>
                      <td>
                        <Connection connected={server.connected} lastSeen={server.lastSeen} />
                        {server.connected && server.connectedSince ? <div className="small muted">for {span((Date.now() - Date.parse(server.connectedSince)) / 1000)}</div> : null}
                      </td>
                      <td className="soft">{server.platform ? `${server.platform} ${server.platformVersion ?? ""}` : ""}{server.pluginVersion ? <div className="small muted">Argos {server.pluginVersion}</div> : null}</td>
                      <td className="soft">{server.lastEventAt ? <Ago at={server.lastEventAt} /> : "None yet"}</td>
                      <td><Minutes values={server.eventsPerMinute} label={server.name} /></td>
                    </tr>
                  ))}
                </Table>
              ) : <Empty title="No server is set up" />}
            </Panel>
            <Panel title="Last warnings and errors">
              {problems.length ? (
                <ol className="problems">
                  {problems.map((problem, index) => (
                    <li key={index}>
                      <span className="line"><Tag tone={problem.level === "ERROR" ? "critical" : "high"}>{problem.level === "ERROR" ? "Error" : "Warning"}</Tag><span className="muted small" title={exactTime(problem.at)}><Ago at={problem.at} />, {problem.source}</span></span>
                      <p className="mono break"><Linked text={problem.message} /></p>
                    </li>
                  ))}
                </ol>
              ) : <p className="muted">None since the Core started.</p>}
            </Panel>
          </div>
        )}
      </Loaded>
    </Page>
  );
}

function Meter({ share, children }: { share: number; children: ReactNode }) {
  const tone = share > 0.9 ? " meter-critical" : share > 0.75 ? " meter-high" : "";
  return (
    <span className="meter-row">
      <span className={`meter${tone}`} aria-hidden><m.span initial={false} animate={{ scaleX: Math.min(1, share) }} transition={{ duration: 0.5, ease: [0.2, 0.8, 0.2, 1] }} /></span>
      <span>{children}</span>
    </span>
  );
}

/** One bar per minute, the newest on the right. The number under the pointer is said in words. */
function Minutes({ values, label, tall }: { values: number[]; label: string; tall?: boolean }) {
  const most = Math.max(...values, 1);
  const total = values.reduce((sum, value) => sum + value, 0);
  return (
    <div className={`minutes${tall ? " minutes-tall" : ""}`} role="img" aria-label={`${label}: ${plural(total, "event")} in the last hour, at most ${most} in a minute`}>
      {values.map((value, index) => (
        <span key={index} className="minute" title={`${values.length - 1 - index === 0 ? "This minute" : `${values.length - 1 - index} min ago`}: ${plural(value, "event")}`}>
          <span style={{ height: value ? `max(2px, ${(value / most) * 100}%)` : "1px" }} data-none={value === 0 || undefined} />
        </span>
      ))}
    </div>
  );
}
