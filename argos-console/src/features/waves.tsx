import { CalendarClock, Gavel, Play, Undo2, X } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import type { BanWaves, Weekday } from "../core/contract";
import { change, send } from "../core/http";
import { useProof } from "../core/proof";
import { useAction, useCore } from "../core/query";
import { useSession } from "../core/session";
import { Ago, Left, When } from "../core/time";
import { names, plural } from "../core/words";
import { useAsk } from "../kit/ask";
import { Button } from "../kit/button";
import { Page, Panel, Row, Table } from "../kit/data";
import { Chips, Field, TextInput, Toggle } from "../kit/field";
import { Go, PlayerLink, Who } from "../kit/marks";
import { Reveal } from "../kit/motion";
import { Empty, Loaded, Note } from "../kit/state";
import { useWaiting } from "./cases/wave";

const DAYS: { value: Weekday; label: string }[] = [
  { value: "MONDAY", label: "Mon" }, { value: "TUESDAY", label: "Tue" }, { value: "WEDNESDAY", label: "Wed" }, { value: "THURSDAY", label: "Thu" },
  { value: "FRIDAY", label: "Fri" }, { value: "SATURDAY", label: "Sat" }, { value: "SUNDAY", label: "Sun" },
];
const ZONES = Intl.supportedValuesOf("timeZone");
const TRIGGER = { schedule: "By schedule", manual: "Started by hand", switched_off: "Ban waves were switched off" };

export function Waves() {
  const query = useCore<BanWaves>("/waves", { every: 30 });
  return (
    <Page title="Ban waves" tab="Ban waves" about="Verdicts for reasons that wait are carried out together, so cheaters cannot tell what gave them away.">
      <Loaded query={query} lines={9}>
        {(waves) => (
          <div className="columns">
            <div className="stack gap-4">
              <Queue waves={waves} />
              <Panel title="Last waves" flush>
                {waves.recent.length ? (
                  <Table label="Last waves" head={[{ key: "at", label: "When" }, { key: "why", label: "Why" }, { key: "by", label: "By" }, { key: "done", label: "Punished", className: "num" }, { key: "failed", label: "Failed", className: "num" }]}>
                    {waves.recent.map((wave) => (
                      <tr key={wave.at}>
                        <td><When at={wave.at} /></td>
                        <td className="soft">{wave.trigger ? TRIGGER[wave.trigger] : "Unknown"}</td>
                        <td><Who person={wave.by} /></td>
                        <td className="num">{wave.issued}</td>
                        <td className={`num${wave.failed ? " tone-critical strong" : ""}`}>{wave.failed}</td>
                      </tr>
                    ))}
                  </Table>
                ) : <Empty title="No wave yet" />}
              </Panel>
            </div>
            {/* Starts over when someone else saves, but not when only the next wave moved. */}
            <Schedule key={JSON.stringify({ ...waves.settings, nextAt: null })} settings={waves.settings} waiting={waves.queue.length} />
          </div>
        )}
      </Loaded>
    </Page>
  );
}

function Queue({ waves }: { waves: BanWaves }) {
  const { queue, settings } = waves;
  const { recent } = useProof();
  const ask = useAsk();
  const run = useAction(async () => {
    await ask({
      title: "Run the ban wave now?", danger: true, action: `Punish ${plural(queue.length, "player")}`,
      body: `${names(queue.map(({ player }) => player.name), 5)} ${queue.length === 1 ? "is" : "are"} punished at once.`,
    });
    return recent("Run the ban wave", () => send("/waves/run"));
  }, { done: "Ban wave is done", refresh: ["/waves", "/cases", "/punishments", "/players", "/dashboard"] });
  return (
    <Panel flush title={queue.length ? `${plural(queue.length, "verdict")} waiting` : "Waiting verdicts"}
      actions={queue.length ? <Button small icon={Play} busy={run.isPending} onClick={() => run.mutate()}>Run now</Button> : null}>
      {queue.length ? (
        <Table label="Verdicts waiting for the ban wave" head={[{ key: "case", label: "Case" }, { key: "for", label: "For" }, { key: "by", label: "Decided by" }, { key: "at", label: "Decided", className: "num" }, { key: "do", label: "Actions", hidden: true }]}>
          {queue.map((one) => <Verdict key={one.caseId} verdict={one} />)}
        </Table>
      ) : <Empty title="Nobody is waiting">{settings.enabled ? "Verdicts for reasons that wait for the wave are listed here until it runs." : "Ban waves are off, so every verdict takes effect at once."}</Empty>}
    </Panel>
  );
}

function Verdict({ verdict: one }: { verdict: BanWaves["queue"][number] }) {
  const { me, may } = useSession();
  const { now, withdraw, drop } = useWaiting(one.caseId, one.player.name);
  return (
    <Row>
      <td><Link to={`/cases/${one.caseId}`} className="muted">#{one.caseId}</Link> <PlayerLink person={one.player} /></td>
      <td>{names(one.reasons)}{one.ipBan ? <span className="muted">, also by IP</span> : null}{one.failure ? <span className="tone-critical wave-failure">{one.failure}</span> : null}</td>
      <td><Who person={one.decidedBy} /></td>
      <td className="num soft"><Ago at={one.decidedAt} /></td>
      <td>
        <span className="row gap-1">
          {may("waves.skip") ? <Button small icon={Gavel} busy={now.isPending} onClick={() => now.mutate()}>Punish now</Button> : null}
          {one.decidedBy.id === me.id && may("cases.decide") ? <Button small tone="quiet" icon={Undo2} busy={withdraw.isPending} onClick={() => withdraw.mutate()}>Take back</Button>
            : <Button small tone="quiet" icon={X} busy={drop.isPending} onClick={() => drop.mutate()}>Drop</Button>}
        </span>
      </td>
    </Row>
  );
}

function Schedule({ settings, waiting }: { settings: BanWaves["settings"]; waiting: number }) {
  const { recent } = useProof();
  const ask = useAsk();
  const [enabled, setEnabled] = useState(settings.enabled);
  const [days, setDays] = useState<ReadonlySet<Weekday>>(new Set(settings.days));
  const [from, setFrom] = useState(settings.from.slice(0, 5));
  const [to, setTo] = useState(settings.to.slice(0, 5));
  const [zone, setZone] = useState(settings.zone);
  const [tried, setTried] = useState(false);
  const save = useAction(async () => {
    if (settings.enabled && !enabled && waiting > 0) {
      await ask({ title: "Switch ban waves off?", body: `${plural(waiting, "waiting verdict")} will be carried out at once.`, action: "Switch off", danger: true });
    }
    return recent("Change the ban waves", () => change("/waves", { enabled, days: DAYS.filter(({ value }) => days.has(value)).map(({ value }) => value), from, to, zone }));
  }, { done: "Schedule saved", refresh: ["/waves", "/cases"] });
  const changed = enabled !== settings.enabled || from !== settings.from.slice(0, 5) || to !== settings.to.slice(0, 5) || zone !== settings.zone
    || days.size !== settings.days.length || settings.days.some((day) => !days.has(day));
  const zoneKnown = ZONES.includes(zone) || zone === "UTC";
  return (
    <Panel title="Schedule">
      <form className="stack gap-4" noValidate onSubmit={(event) => {
        event.preventDefault();
        setTried(true);
        if (!enabled || (days.size && from && to && zoneKnown)) {
          save.mutate();
        }
      }}>
        {settings.enabled && settings.nextAt ? <Note icon={CalendarClock}>Next wave <When at={settings.nextAt} />, <Left until={settings.nextAt} over="any moment now" />.</Note> : null}
        <Toggle checked={enabled} onChange={setEnabled} label="Ban waves" hint={<>Which reasons wait is set in the <Go to="/manage/catalog">catalogue</Go>.</>} />
        <Reveal show={enabled}>
          <div className="stack gap-4">
            <div className="stack gap-2">
              <span className="field-label">Days</span>
              <Chips label="Days with a ban wave" value={days} onChange={setDays} options={DAYS} />
              {tried && !days.size ? <p className="field-error" role="alert">Choose at least one day</p> : null}
            </div>
            <div className="pair">
              <Field label="Between"><TextInput type="time" value={from} onChange={setFrom} required /></Field>
              <Field label="and"><TextInput type="time" value={to} onChange={setTo} required /></Field>
            </div>
            <p className="field-hint">The wave runs at a random moment in this window, so nobody can wait for it.</p>
            <Field label="Time zone" error={tried && !zoneKnown ? "Choose a time zone from the list" : null}>
              <TextInput value={zone} onChange={setZone} list="time-zones" autoComplete="off" spellCheck={false} />
            </Field>
            <datalist id="time-zones">{ZONES.map((one) => <option key={one} value={one} />)}</datalist>
          </div>
        </Reveal>
        <div><Button type="submit" tone="primary" busy={save.isPending} disabled={!changed}>Save schedule</Button></div>
      </form>
    </Panel>
  );
}
