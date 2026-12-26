import { Flag, MessageSquareText, ShieldAlert } from "lucide-react";
import { Link } from "react-router";
import type { CaseRow } from "../../core/contract";
import { Ago, Left } from "../../core/time";
import { ORIGIN, plural } from "../../core/words";
import { Tip } from "../../kit/button";
import { Row, Table } from "../../kit/data";
import { CaseState, Online, PriorityMark, Who } from "../../kit/marks";

/** What speaks against the player, as counts with an icon; the words come with the tooltip and for screen readers. */
export function Signals({ row }: { row: CaseRow }) {
  return (
    <span className="row gap-3">
      {row.securityBan ? <Tip text="Security ban in force"><span className="mark tone-critical"><ShieldAlert size={15} aria-label="Security ban in force" /></span></Tip> : null}
      <Tip text={plural(row.reports, "report")}>
        <span className="mark" data-none={row.reports === 0 || undefined}><MessageSquareText size={15} aria-hidden />{row.reports}<span className="sr-only"> reports</span></span>
      </Tip>
      <Tip text={plural(row.flags, "anticheat flag")}>
        <span className="mark" data-none={row.flags === 0 || undefined}><Flag size={15} aria-hidden />{row.flags}<span className="sr-only"> flags</span></span>
      </Tip>
    </span>
  );
}

const HEAD = [
  { key: "priority", label: "Priority" },
  { key: "case", label: "Case" },
  { key: "state", label: "State" },
  { key: "signals", label: "Signals" },
  { key: "origin", label: "From", className: "case-from" },
  { key: "assignee", label: "Handled by" },
  { key: "age", label: "Opened", className: "num case-age" },
  { key: "score", label: "Score", className: "num" },
];

export function CaseTable({ rows, brief, picked, onPick }: {
  rows: CaseRow[];
  /** Fewer columns, for the overview. */
  brief?: boolean;
  picked?: number | null;
  onPick?: (id: number) => void;
}) {
  return (
    <Table label="Cases" head={brief ? HEAD.filter(({ key }) => key !== "origin") : HEAD} className={onPick ? "table-pick" : ""}>
      {rows.map((row) => (
        <Row key={row.id} data-picked={picked === row.id || undefined} onClick={onPick ? (event) => {
          // Links and marked text keep working as they do everywhere.
          if (!(event.target as Element).closest("a, button") && !window.getSelection()?.toString()) {
            onPick(row.id);
          }
        } : undefined}>
          <td><PriorityMark priority={row.priority} /></td>
          <td className="nowrap">
            <span className="row">
              <Link to={`/cases/${row.id}`} className="name"><span className="muted">#{row.id}</span> {row.player.name}</Link>
              <Online online={row.online} />
            </span>
          </td>
          <td>
            <CaseState row={row} />
            {row.status === "WAITING" && row.waitingFor ? (
              <span className="case-wait small muted" title={row.waitingFor}>
                {row.waitingFor}{row.waitingUntil ? <>, <Left until={row.waitingUntil} over="time is up" /></> : null}
              </span>
            ) : null}
          </td>
          <td><Signals row={row} /></td>
          {brief ? null : <td className="soft case-from">{ORIGIN[row.origin]}</td>}
          <td>{row.assignee ? <Who person={row.assignee} /> : <span className="muted">{row.status === "CLOSED" ? "Argos" : "Nobody"}</span>}</td>
          <td className="num soft case-age"><Ago at={row.openedAt} bare /></td>
          <td className="num"><Score row={row} /></td>
        </Row>
      ))}
    </Table>
  );
}

/** The score with its two halves: how likely it is that something is wrong, and how much it hurries. */
export function Score({ row }: { row: Pick<CaseRow, "score" | "risk" | "urgency"> }) {
  return (
    <Tip text={`Risk ${row.risk}, urgency ${row.urgency}`}>
      <span className="score">
        <span className="strong">{row.score}</span>
        <span className="score-bar" aria-hidden><span style={{ width: `${Math.min(100, row.score)}%` }} /></span>
      </span>
    </Tip>
  );
}
