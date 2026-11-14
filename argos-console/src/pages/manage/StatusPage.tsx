import { useQuery } from "@tanstack/react-query";
import { CircleAlert, CircleCheck, TriangleAlert } from "lucide-react";
import { useState } from "react";
import { get } from "../../api/client";
import { formatDate, formatDateTime } from "../../lib/format";
import { useSession } from "../../session/session";
import { ErrorNote, Facts, Loading, Section, When } from "../../ui/bits";

interface Status {
  at: string;
  core: {
    version: string;
    startedAt: string;
    java: string;
    memoryUsed: number;
    memoryMax: number;
    cpuLoad: number | null;
    processors: number;
    threads: number;
    appeals: boolean;
    publicUrl: string;
    geoIp: {
      downloads: boolean;
      databases: { type: string; builtAt: string }[];
      error: string | null;
    };
  };
  database: {
    reachable: boolean;
    latencyMillis: number;
    version: string | null;
    sizeBytes: number | null;
    migration: string | null;
    pool: { active: number; idle: number; total: number; waiting: number } | null;
  };
  servers: {
    id: number;
    name: string;
    role: "AGENT" | "GATEWAY";
    connected: boolean;
    connectedSince: string | null;
    lastSeen: string | null;
    lastEventAt: string | null;
    platform: string | null;
    platformVersion: string | null;
    pluginVersion: string | null;
    eventsPerMinute: number[];
  }[];
  eventsPerMinute: number[];
  notices: { level: "warning" | "error"; text: string }[];
  problems: { at: string; level: "WARN" | "ERROR"; source: string; message: string }[];
}

const bytes = (value: number) => value >= 1024 ** 3 ? `${(value / 1024 ** 3).toFixed(1)} GB`
  : `${Math.round(value / 1024 ** 2)} MB`;

function since(at: string): string {
  const minutes = Math.floor((Date.now() - new Date(at).getTime()) / 60_000);
  if (minutes < 60) {
    return `${minutes} min`;
  }
  const hours = Math.floor(minutes / 60);
  return hours < 48 ? `${hours} h ${minutes % 60} min` : `${Math.floor(hours / 24)} days`;
}

/** "GeoLite2-ASN of 11 Nov 2026, GeoLite2-Country of 11 Nov 2026, updated by the Core" */
function geoIp(status: Status["core"]["geoIp"]): string {
  if (status.databases.length === 0) {
    return status.downloads ? "waiting for the first download" : "not set up";
  }
  return status.databases.map((database) => `${database.type} of ${formatDate(database.builtAt)}`).join(", ")
    + (status.downloads ? ", updated by the Core" : "");
}

/** Whether the Core, its database and the servers are well, how busy they are, and what went wrong lately. */
export default function StatusPage() {
  const { can } = useSession();
  const status = useQuery({
    queryKey: ["status"],
    queryFn: () => get<Status>("/status"),
    enabled: can("status.view"),
    refetchInterval: 10_000,
  });
  if (!can("status.view")) {
    return <p className="text-ink-2">Your role does not see the status page.</p>;
  }
  if (status.isPending) {
    return <Loading />;
  }
  if (status.isError) {
    return <ErrorNote error={status.error} />;
  }
  const data = status.data;
  const connected = data.servers.filter((server) => server.connected).length;
  return (
    <div className="flex flex-col gap-10">
      <div className="flex flex-col gap-1">
        <h2 className="text-[1.25rem]">Status</h2>
        <p className="text-ink-2">Updated every 10 seconds; last at {formatDateTime(data.at)}.</p>
      </div>

      <Overview data={data} connected={connected} />

      <Section title="Events" id="status-events">
        <EventChart values={data.eventsPerMinute} label="Events from all servers per minute, over the last hour" />
      </Section>

      <Section title="Servers" id="status-servers">
        <div className="overflow-x-auto">
          <table className="dense w-full border-collapse text-left">
            <thead>
              <tr className="border-b border-line text-[0.8125rem] text-ink-3">
                <th scope="col" className="py-2 pr-4 font-medium">Server</th>
                <th scope="col" className="py-2 pr-4 font-medium">State</th>
                <th scope="col" className="py-2 pr-4 font-medium">Software</th>
                <th scope="col" className="py-2 pr-4 font-medium">Events, last hour</th>
                <th scope="col" className="py-2 font-medium">Last event</th>
              </tr>
            </thead>
            <tbody>
              {data.servers.map((server) => (
                <tr key={server.id} className="border-b border-line align-top">
                  <td className="py-2 pr-4">
                    <span className="font-medium">{server.name}</span>
                    <span className="block text-[0.8125rem] text-ink-3">{server.role === "GATEWAY" ? "Proxy" : "Game server"}</span>
                  </td>
                  <td className="py-2 pr-4 text-[0.875rem]">
                    {server.connected ? (
                      <span className="flex items-center gap-1.5 text-good">
                        <CircleCheck aria-hidden className="size-4" /> connected for {since(server.connectedSince!)}
                      </span>
                    ) : (
                      <span className="flex items-center gap-1.5 text-danger">
                        <CircleAlert aria-hidden className="size-4" /> not connected
                        {server.lastSeen ? <span className="text-ink-3">, last <When at={server.lastSeen} /></span> : null}
                      </span>
                    )}
                  </td>
                  <td className="py-2 pr-4 text-[0.8125rem] text-ink-2">
                    {server.platform ? `${server.platform} ${server.platformVersion ?? ""}` : "–"}
                    {server.pluginVersion ? <span className="block text-ink-3">Argos {server.pluginVersion}</span> : null}
                  </td>
                  <td className="py-2 pr-4">
                    <EventChart values={server.eventsPerMinute} label={`Events from ${server.name} per minute`} small />
                  </td>
                  <td className="whitespace-nowrap py-2 text-[0.8125rem] text-ink-2">
                    {server.lastEventAt ? <When at={server.lastEventAt} /> : "–"}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Section>

      <Section title="Recent problems" id="status-problems">
        <p className="text-[0.875rem] text-ink-3">Warnings and errors the Core logged since it started, newest first.</p>
        {data.problems.length === 0 ? <p className="text-ink-2">None since the start.</p> : (
          <ul className="m-0 flex list-none flex-col p-0">
            {data.problems.map((problem, index) => (
              <li key={index} className="flex flex-col gap-0.5 border-b border-line py-2 last:border-0">
                <span className="flex flex-wrap items-center gap-2 text-[0.8125rem]">
                  <span className={`rounded px-1.5 py-0.5 text-xs font-semibold ${problem.level === "ERROR"
                    ? "bg-danger-soft text-danger" : "bg-p3-soft text-p3"}`}>{problem.level === "ERROR" ? "error" : "warning"}</span>
                  <span className="text-ink-3">{problem.source}, <When at={problem.at} /></span>
                </span>
                <span className="break-words font-mono text-[0.8125rem]">{problem.message}</span>
              </li>
            ))}
          </ul>
        )}
      </Section>
    </div>
  );
}

function Overview({ data, connected }: { data: Status; connected: number }) {
  const memory = data.core.memoryUsed / data.core.memoryMax;
  return (
    <div className="flex flex-col gap-6">
      {data.notices.length > 0 ? (
        <ul className="m-0 flex list-none flex-col gap-2 p-0">
          {data.notices.map((notice, index) => (
            <li key={index} className={`flex items-start gap-2 rounded-md px-3 py-2 ${notice.level === "error"
              ? "bg-danger-soft text-danger" : "bg-p3-soft text-p3"}`}>
              {notice.level === "error" ? <CircleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
                : <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />}
              <span className="text-ink">{notice.text}</span>
            </li>
          ))}
        </ul>
      ) : (
        <p className="flex items-center gap-2 rounded-md bg-good-soft px-3 py-2">
          <CircleCheck aria-hidden className="size-4 text-good" /> Everything looks well.
        </p>
      )}
      <div className="grid gap-6 md:grid-cols-3">
        <div className="flex flex-col gap-2">
          <h3>Core</h3>
          <Facts items={[
            ["Version", data.core.version],
            ["Running for", since(data.core.startedAt)],
            ["Memory", `${bytes(data.core.memoryUsed)} of ${bytes(data.core.memoryMax)} (${Math.round(memory * 100)} %)`],
            ["Processor", data.core.cpuLoad === null ? `${data.core.processors} cores`
              : `${Math.round(data.core.cpuLoad * 100)} % of ${data.core.processors} cores`],
            ["Java", data.core.java],
            ["Appeals", data.core.appeals ? "on" : "off"],
            ["GeoIP", geoIp(data.core.geoIp)],
          ]} />
        </div>
        <div className="flex flex-col gap-2">
          <h3>Database</h3>
          {data.database.reachable ? (
            <Facts items={[
              ["Answers in", `${data.database.latencyMillis} ms`],
              ["PostgreSQL", data.database.version ?? "–"],
              ["Size", data.database.sizeBytes === null ? "–" : bytes(data.database.sizeBytes)],
              ["Connections", data.database.pool ? `${data.database.pool.active} busy, ${data.database.pool.idle} idle`
                + (data.database.pool.waiting ? `, ${data.database.pool.waiting} waiting` : "") : "–"],
              ["Schema", data.database.migration ?? "–"],
            ]} />
          ) : <p className="text-danger">Not reachable</p>}
        </div>
        <div className="flex flex-col gap-2">
          <h3>Servers</h3>
          <p className="text-[2rem] font-semibold leading-none">{connected}<span className="text-[1rem] font-normal text-ink-3"> of {data.servers.length} connected</span></p>
          <p className="text-[0.875rem] text-ink-2">
            {data.eventsPerMinute.reduce((sum, value) => sum + value, 0).toLocaleString()} events in the last hour
          </p>
        </div>
      </div>
    </div>
  );
}

/** Events per minute as thin bars, the current minute on the right; hover or focus a bar for its count. */
function EventChart({ values, label, small = false }: { values: number[]; label: string; small?: boolean }) {
  const [hover, setHover] = useState<number | null>(null);
  const max = Math.max(1, ...values);
  const width = small ? 180 : 720;
  const height = small ? 28 : 120;
  const step = width / values.length;
  const bar = Math.max(1, step - 2);
  const total = values.reduce((sum, value) => sum + value, 0);
  const shown = hover === null ? null : values[hover]!;
  return (
    <div className={`flex flex-col gap-1 ${small ? "w-[180px]" : "w-full max-w-[720px]"}`}>
      {small ? null : (
        <p className="text-[0.8125rem] text-ink-3" aria-live="polite">
          {hover === null ? `${total.toLocaleString()} in the last hour`
            : `${shown!.toLocaleString()} events ${values.length - 1 - hover === 0 ? "this minute"
              : `${values.length - 1 - hover} min ago`}`}
        </p>
      )}
      <svg viewBox={`0 0 ${width} ${height}`} className="h-auto w-full" role="img"
        aria-label={`${label}: ${total} in total, at most ${max === 1 && total === 0 ? 0 : max} in one minute`}
        onMouseLeave={() => setHover(null)}>
        <line x1={0} x2={width} y1={height - 0.5} y2={height - 0.5} stroke="var(--line)" />
        {values.map((value, index) => {
          const barHeight = value === 0 ? 0 : Math.max(2, (value / max) * (height - 4));
          return (
            <g key={index} onMouseEnter={() => setHover(index)}>
              {/* The hit target is the whole column, wider and taller than the bar. */}
              <rect x={index * step} y={0} width={step} height={height} fill="transparent">
                <title>{`${value} events, ${values.length - 1 - index} min ago`}</title>
              </rect>
              {barHeight > 0 ? (
                <rect x={index * step + 1} y={height - barHeight} width={bar} height={barHeight} rx={Math.min(2, bar / 2)}
                  fill="var(--teal)" opacity={hover === null || hover === index ? 1 : 0.45} />
              ) : null}
            </g>
          );
        })}
      </svg>
      {small ? <span className="text-xs text-ink-3">{total.toLocaleString()}</span> : null}
    </div>
  );
}
