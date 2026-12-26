import { Bookmark, ChevronRight, FolderOpen, ScanEye, Server } from "lucide-react";
import { memo, useMemo, useState, type ReactNode } from "react";
import type { Person, PunishmentRow, TimelineEntry } from "../../core/contract";
import { send } from "../../core/http";
import { useAction } from "../../core/query";
import { useSession } from "../../core/session";
import { clockMinutes, clockTime, dayName, exactTime, moment, span } from "../../core/time";
import { PUNISHMENT_SOURCE, clientName, list, personIn, plural, punishmentName, sentence, text } from "../../core/words";
import { Button, ButtonLink, Copy } from "../../kit/button";
import { Fact, Facts, Tag } from "../../kit/data";
import { Field, TextArea } from "../../kit/field";
import { iconOf, toneOf } from "../../kit/lanes";
import { Go, Linked, Named, PlayerLink, Who } from "../../kit/marks";
import { Reveal } from "../../kit/motion";
import { Modal } from "../../kit/overlay";
import { Empty } from "../../kit/state";
import { checkPage, punishmentPage } from "../../shell/places";
import { Around } from "./around";
import { storyOf, type Chapter, type Happening, type Stay, type Visit } from "./story";

const STEP = 100;

/** What happened, told visit by visit and server by server, in the order the entries come in. */
export const Story = memo(function Story({ entries, visits, player, here, complete, onPoint }: {
  entries: TimelineEntry[];
  visits: Visit[];
  player: Person;
  /** The case this is shown in, which needs no link to itself. */
  here?: number;
  /** Everything there is has been loaded, so what lies outside of all visits really happened offline. */
  complete: boolean;
  onPoint: (at: number | null) => void;
}) {
  const [count, setCount] = useState(STEP);
  const [open, setOpen] = useState<ReadonlySet<string>>(new Set());
  const [near, setNear] = useState<{ server: string; at: string } | null>(null);
  const [mark, setMark] = useState<string | null>(null);
  const chapters = useMemo(() => storyOf(entries.slice(0, count), visits), [entries, count, visits]);
  if (entries.length === 0) {
    return <Empty title="Nothing happened here">Pick a longer stretch of time or other kinds of events.</Empty>;
  }
  const flip = (key: string) => setOpen((before) => {
    const next = new Set(before);
    if (!next.delete(key)) {
      next.add(key);
    }
    return next;
  });
  return (
    <div className="story" onMouseLeave={() => onPoint(null)} onBlur={() => onPoint(null)}>
      {chapters.map((chapter) => (
        <section key={chapter.key}>
          <Heading chapter={chapter} offline={complete || chapter.at > (visits[0]?.from ?? Infinity)} />
          <ol className="happenings">
            {chapter.parts.map((part, index) => (
              <PartOf key={part.stay ? `${part.stay.server}-${part.stay.from}` : `none-${index}`} stay={part.stay} visit={chapter.visit}>
                {part.happenings.map((happening) => (
                  <Line key={happening.key} happening={happening} stay={part.stay} here={here} opened={open.has(happening.key)}
                    onFlip={() => flip(happening.key)} onPoint={onPoint}>
                    <More happening={happening} here={here} onNear={setNear} onMark={setMark} />
                  </Line>
                ))}
              </PartOf>
            ))}
          </ol>
        </section>
      ))}
      {entries.length > count ? (
        <div><Button onClick={() => setCount(count + STEP * 2)}>Show more, {entries.length - count} left</Button></div>
      ) : null}
      <Around place={near} player={player} onClose={() => setNear(null)} />
      <MarkMoment at={mark} player={player.id} here={here} onClose={() => setMark(null)} />
    </div>
  );
});

/** "01:59 to 02:40", with the day of the end when it is another one. */
const stretch = (from: number, to: number, open: boolean) =>
  `${clockMinutes(from)} to ${open ? "now" : `${dayName(from) === dayName(to) ? "" : `${dayName(to)}, `}${clockMinutes(to)}`}`;

/** Kinds that need nobody online. */
const REMOTE = new Set<TimelineEntry["kind"]>(["case", "punishment", "note", "report"]);

function Heading({ chapter, offline }: { chapter: Chapter; offline: boolean }) {
  const { visit, at, parts } = chapter;
  if (!visit) {
    const away = offline && parts.every(({ happenings }) => happenings.every(({ entries }) => REMOTE.has(entries[0].kind)));
    return <header className="visit-head"><h3>{dayName(at)}</h3>{away ? <span className="muted">while offline</span> : null}</header>;
  }
  const how = [visit.via ? `through ${visit.via}` : null, visit.brand ? clientName(visit.brand) : null].filter(Boolean).join(", ");
  return (
    <header className="visit-head">
      <h3>{dayName(visit.from)}, {stretch(visit.from, visit.to, visit.open)}</h3>
      <span className="muted">{span((visit.to - visit.from) / 1000)} online{how ? `, ${how}` : ""}</span>
    </header>
  );
}

/** The time on one server, with what happened there. */
function PartOf({ stay, visit, children }: { stay: Stay | null; visit: Visit | null; children: ReactNode }) {
  return (
    <>
      {stay ? (
        <li className="stay">
          <span className="happening-node"><Server size={13} aria-hidden /></span>
          <h4><span className="strong">{stay.server}</span> <span className="muted">{stretch(stay.from, stay.to, visit?.open === true && stay.to === visit.to)}, {span((stay.to - stay.from) / 1000)}</span></h4>
        </li>
      ) : null}
      {children}
    </>
  );
}

function Line({ happening, stay, here, opened, onFlip, onPoint, children }: {
  happening: Happening;
  stay: Stay | null;
  here?: number;
  opened: boolean;
  onFlip: () => void;
  onPoint: (at: number | null) => void;
  children: ReactNode;
}) {
  const { entries } = happening;
  const [entry] = entries;
  const Icon = iconOf(entry.kind);
  const server = text(entry.data.server);
  const point = () => onPoint(Date.parse(entry.at));
  return (
    <li className="happening-slot">
      <div className="happening" data-tone={toneOf(entry)} onMouseEnter={point} onFocus={point} onClick={(event) => {
        // Links and marked text keep working as they do everywhere.
        if (!(event.target as Element).closest("a, button") && !window.getSelection()?.toString()) {
          onFlip();
        }
      }}>
        <time dateTime={entry.at} className="event-time">{clockTime(entry.at)}</time>
        <span className="happening-node"><Icon size={13} aria-hidden /></span>
        <div className="happening-text break">
          <Said entries={entries} here={here} />
          {server && server !== stay?.server ? <span className="muted"> on {server}</span> : null}
        </div>
        <button type="button" className="log-open" aria-expanded={opened} aria-label="Details" onClick={onFlip}><ChevronRight size={15} aria-hidden /></button>
      </div>
      <Reveal show={opened}>{children}</Reveal>
    </li>
  );
}

/** The Core writes some titles with its own keywords; here they read like the rest of the Console. */
function Said({ entries, here }: { entries: Happening["entries"]; here?: number }) {
  const [entry] = entries;
  const { kind, title, detail, data } = entry;
  const by = personIn(data.by);
  const times = entries.length > 1 ? <> <Tag>{entries.length} times</Tag></> : null;
  switch (kind) {
    case "chat": return <><span className="sr-only">Said: </span>{detail}{times}</>;
    case "command": return <><span className="sr-only">Command: </span><code>{detail}</code>{times}</>;
    case "flag": {
      const flags = entries.reduce((sum, one) => sum + (typeof one.data.count === "number" ? one.data.count : 1), 0);
      const level = Math.max(...entries.map((one) => Number(one.data.violations) || 0));
      return (
        <>
          <Go to={checkPage(`${text(data.source)} ${text(data.check)}`)} className="strong">{text(data.check) ?? title}</Go>, {plural(flags, "flag")}{level ? ` up to level ${level}` : ""}
          {text(data.source) ? <span className="muted"> by {text(data.source)}</span> : null}
          {data.silent === true ? <> <Tag>silent</Tag></> : null}{data.experimental === true ? <> <Tag>experimental</Tag></> : null}
        </>
      );
    }
    case "report":
    case "reported": {
      const person = personIn(data.player);
      const about = / for ([\w ]+)$/.exec(title)?.[1];
      return (
        <>
          <span className="strong">{kind === "report" ? "Reported" : "Reported someone"}{about ? ` for ${sentence(about).toLowerCase()}` : ""}</span>
          {person ? <span className="soft">{kind === "report" ? " by " : ": "}<PlayerLink person={person} /></span> : null}
          {detail ? <span className="quote happening-quote">{detail}</span> : null}
        </>
      );
    }
    case "filtered": {
      const rule = text(data.rule);
      const id = text(data.ruleId);
      return (
        <>
          <span className="strong">{rule && id ? <>{title.slice(0, -rule.length - 1)}<Go to={`/manage/panoptes/rules/${id}`}>{rule}</Go>)</> : title}</span>{times}
          {detail ? <span className="quote happening-quote">{detail}</span> : null}
        </>
      );
    }
    case "punishment": {
      const type = text(data.type);
      return (
        <>
          <Go to={punishmentPage(text(data.id) ?? "")} className="strong">{type && title.startsWith(type) ? punishmentName(type) + title.slice(type.length) : title}</Go>
          {by ? <span className="soft"> by <Who person={by} /></span> : null}
          {detail ? <span className="quote happening-quote"><Linked text={detail} here={here} /></span> : null}
        </>
      );
    }
    case "note": return <><span className="strong"><Named text={title} person={by} /></span>{detail ? <span className="quote happening-quote"><Linked text={detail} here={here} /></span> : null}</>;
    case "case": return <><span className="strong"><Linked text={title.replace(/: ([A-Z]+)$/, (_, word: string) => `: ${word.toLowerCase()}`)} here={here} /></span> <span className="soft"><Named text={detail ?? ""} person={by} /></span></>;
    // The message of a kill only repeats its title, so it waits in the details.
    case "kill": return <><Named text={title} person={personIn(data.player)} />{times}</>;
    default: return <><Named text={title} person={personIn(data.player)} />{detail ? <span className="soft">, {detail}</span> : null}{times}</>;
  }
}

/** What an opened line shows: the exact facts, each time it happened, and what can be done from here. */
function More({ happening, here, onNear, onMark }: {
  happening: Happening;
  here?: number;
  onNear: (place: { server: string; at: string }) => void;
  onMark: (at: string) => void;
}) {
  const { may } = useSession();
  const { entries } = happening;
  const [entry] = entries;
  const server = text(entry.data.server);
  const caseId = text(entry.data.caseId);
  const around = server && may("players.moment");
  // An entry about the case itself has its number in the text, as a link.
  const linked = caseId && caseId !== String(here) && entry.kind !== "case";
  return (
    <div className="happening-more">
      {entries.length > 1 ? (
        <ol className="times">
          {entries.map((one, index) => (
            <li key={index}><time dateTime={one.at} title={exactTime(one.at)} className="event-time">{clockTime(one.at)}</time><span className="soft break">{briefly(one)}</span></li>
          ))}
        </ol>
      ) : (
        <Facts>
          <Fact label="Time">{exactTime(entry.at)}</Fact>
          {factsOf(entry).map(([label, value]) => <Fact key={label} label={label}>{value}</Fact>)}
        </Facts>
      )}
      {around || linked || may("notes.write") ? (
        <div className="line">
          {around ? <Button small icon={ScanEye} onClick={() => onNear({ server, at: entry.at })}>What happened around it</Button> : null}
          {may("notes.write") ? <Button small icon={Bookmark} onClick={() => onMark(entry.at)}>Mark this moment</Button> : null}
          {linked ? <ButtonLink small icon={FolderOpen} to={`/cases/${caseId}`}>Open case #{caseId}</ButtonLink> : null}
        </div>
      ) : null}
    </div>
  );
}

function factsOf({ kind, detail, data }: TimelineEntry): [string, ReactNode][] {
  const facts: [string, ReactNode][] = [];
  const add = (label: string, value: ReactNode) => {
    if (value !== null && value !== "") {
      facts.push([label, value]);
    }
  };
  const spot = /(-?[\d.]+), (-?[\d.]+), (-?[\d.]+)$/.exec(text(data.place) ?? "");
  const where = [text(data.place), text(data.server)].filter(Boolean).join(" on ");
  add("Where", spot ? <>{where}<Copy text={spot.slice(1).join(" ")} label="Copy coordinates" /></> : where);
  switch (kind) {
    case "flag":
      add("Ping", text(data.ping) ? `${text(data.ping)} ms` : null);
      add("The check said", detail ? <code>{detail}</code> : null);
      break;
    case "kill": add("Message", detail); break;
    case "filtered":
      add("Checked", text(data.trigger) ? sentence(text(data.trigger)!) : null);
      add("Then", data.testMode === true ? "Test mode, nothing was done" : sentence(list(data.actions).join(", ")));
      break;
    case "punishment":
      add("Ends", text(data.endsAt) ? moment(text(data.endsAt)!) : "Never");
      add("Issued", text(data.source) ? PUNISHMENT_SOURCE[text(data.source) as PunishmentRow["source"]] ?? null : null);
      break;
    case "note": add("Written", text(data.writtenAt) ? moment(text(data.writtenAt)!) : null); break;
  }
  return facts;
}

/** One of several times, in a few words. */
function briefly({ kind, detail, data }: TimelineEntry): string {
  const parts = kind === "flag"
    ? [plural(typeof data.count === "number" ? data.count : 1, "flag"), text(data.violations) ? `level ${text(data.violations)}` : null, text(data.ping) ? `${text(data.ping)} ms ping` : null, detail]
    : [kind === "game" || kind === "kill" ? detail : null, text(data.place)];
  return parts.filter(Boolean).join(", ");
}

/** A note that stands at the moment it is about, so others find that moment again. From a case, it is one of its notes. */
function MarkMoment({ at, player, here, onClose }: { at: string | null; player: string; here?: number; onClose: () => void }) {
  const [body, setBody] = useState("");
  const save = useAction(() => send(here === undefined ? `/players/${player}/notes` : `/cases/${here}/notes`, { body: body.trim(), moment: at }), {
    done: "Moment marked", refresh: [`/players/${player}`, "/cases"], then: () => { setBody(""); onClose(); },
  });
  return (
    <Modal open={at !== null} onClose={onClose} title="Mark this moment" description={at ? moment(at) : null}
      onSubmit={() => body.trim() && save.mutate()}
      footer={(
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" tone="primary" busy={save.isPending} disabled={!body.trim()}>Mark moment</Button>
        </>
      )}>
      <Field label="What is worth seeing here?">
        <TextArea value={body} onChange={setBody} maxLength={4000} autoFocus />
      </Field>
    </Modal>
  );
}
