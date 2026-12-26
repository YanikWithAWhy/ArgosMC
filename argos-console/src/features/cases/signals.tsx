import { ShieldAlert } from "lucide-react";
import type { CheckSummary, Report } from "../../core/contract";
import { Ago, clockTime } from "../../core/time";
import { plural, sentence } from "../../core/words";
import { Copy } from "../../kit/button";
import { Tag } from "../../kit/data";
import { Go, PlayerLink } from "../../kit/marks";
import { Empty, Note } from "../../kit/state";
import { checkPage } from "../../shell/places";

/** Why the case exists: who reported what, and what the anticheat saw. */
export function ReportsAndFlags({ reports, flags, securityBan }: { reports: Report[]; flags: CheckSummary[]; securityBan: boolean }) {
  return (
    <div className="stack gap-5">
      {securityBan ? <Note tone="critical" icon={ShieldAlert}>This player is locked out by a security ban until the case is decided.</Note> : null}
      {flags.length ? (
        <section className="stack gap-2">
          <h3>Anticheat</h3>
          <Checks flags={flags} />
        </section>
      ) : null}
      {reports.length ? (
        <section className="stack gap-3">
          <h3>Reports</h3>
          <ul className="stack gap-4">{reports.map((report) => <OneReport key={report.id} report={report} />)}</ul>
        </section>
      ) : null}
      {!reports.length && !flags.length ? <Empty title="No reports and no flags">Someone opened this case by hand. The notes may say why.</Empty> : null}
    </div>
  );
}

/** Flags per check, as bars to compare: the check that fired most is the longest. */
export function Checks({ flags }: { flags: CheckSummary[] }) {
  const most = Math.max(...flags.map((flag) => flag.flags), 1);
  return (
    <ul className="checks">
      {flags.map((flag) => (
        <li key={`${flag.source}-${flag.check}`} className="check-line">
          <span className="cut"><Go to={checkPage(`${flag.source} ${flag.check}`)} className="strong">{flag.check}</Go> <span className="muted">{flag.source}</span></span>
          <span className="check-bar" aria-hidden><span className={flag.silent ? "is-silent" : undefined} style={{ width: `${(flag.flags / most) * 100}%` }} /></span>
          <span className="num">{plural(flag.flags, "flag")}</span>
          <span className="muted num">level {flag.maxViolations}</span>
          <span className="muted num"><Ago at={flag.lastAt} /></span>
          {flag.silent ? <Tag>silent</Tag> : <span />}
        </li>
      ))}
    </ul>
  );
}

function OneReport({ report }: { report: Report }) {
  const target = report.evidence?.target;
  const chat = target?.chat ?? [];
  const spot = target?.x === undefined ? null : [target.x, target.y, target.z].map((one) => Math.round(one ?? 0));
  const place = target?.world ? `${target.world}${spot ? ` at ${spot.join(", ")}` : ""}` : null;
  return (
    <li className="report">
      <div className="line">
        <span className="strong">{sentence(report.category)}</span>
        <span className="muted">by <PlayerLink person={report.reporter} /> <Ago at={report.createdAt} />{report.server ? ` on ${report.server}` : ""}</span>
      </div>
      {report.comment ? <p className="prose">{report.comment}</p> : null}
      {place || target?.ping !== undefined || chat.length ? (
        <details className="fold">
          <summary>What the server saw then</summary>
          <div className="stack gap-2">
            {place || target?.ping !== undefined ? (
              <p className="soft">{place}{place && spot ? <Copy text={spot.join(" ")} label="Copy coordinates" /> : null}{target?.ping === undefined ? "" : `${place ? (spot ? " " : ", ") : ""}${target.ping} ms ping`}</p>
            ) : null}
            {chat.length ? (
              <ol className="transcript">
                {chat.map((line, index) => (
                  <li key={index}><span className="muted">{line.time ? clockTime(line.time) : ""}</span> <span className="break">{line.message}</span></li>
                ))}
              </ol>
            ) : null}
          </div>
        </details>
      ) : null}
    </li>
  );
}
