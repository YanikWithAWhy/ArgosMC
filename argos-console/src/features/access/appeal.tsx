import { useState } from "react";
import type { AppealPage, OwnAppeal, OwnPunishment } from "../../core/contract";
import { explain, send } from "../../core/http";
import { keyOf, queries, useAction, useCore } from "../../core/query";
import { Left, When } from "../../core/time";
import { punishmentName, punishmentWord } from "../../core/words";
import { Button } from "../../kit/button";
import { Fact, Facts, Tag } from "../../kit/data";
import { Field, TextArea, TextInput } from "../../kit/field";
import { Reveal, Swap } from "../../kit/motion";
import { Empty, Loaded, Note } from "../../kit/state";
import { Scene, Steps } from "./scene";

const show = (page: AppealPage) => queries.setQueryData(keyOf("/appeal"), page);

/**
 * Public: a banned player appeals and reads the answer. They get in with the code from their own ban screen, which
 * nobody sees who cannot log in with the account.
 */
export function PublicAppeal() {
  // While someone waits for an answer here, it shows by itself.
  const query = useCore<AppealPage>("/appeal", { every: 60 });
  const own = query.data?.own;
  return (
    <Scene title={own ? "Your appeal" : "Appeal a ban"}
      about={own ? <>For the account <span className="strong" translate="no">{own.name}</span></> : "Tell the staff why your ban should end, and read their answer here."}>
      <Loaded query={query} lines={3}>
        {({ enabled }) => enabled ? (
          <Swap id={own ? "own" : "door"} className="stack gap-5">
            {own ? <Own punishments={own.punishments} /> : <Door />}
          </Swap>
        ) : <Note tone="high">This network does not take appeals here. Ask its staff how to appeal.</Note>}
      </Loaded>
    </Scene>
  );
}

const LENGTH = 8;

function Door() {
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const letters = code.replace(/[^a-z0-9]/gi, "").toUpperCase();
  const submit = async () => {
    if (letters.length !== LENGTH) {
      setProblem(`The code has ${LENGTH} letters and digits`);
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      show(await send<AppealPage>("/appeal/enter", { code: letters }));
    } catch (error) {
      setProblem(explain(error));
      setBusy(false);
    }
  };
  return (
    <>
      <p>Join the server with your banned account. The ban screen shows a code, which proves that the account is yours.</p>
      <BanScreen letters={letters} />
      <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); void submit(); }}>
        <Field label="Code from your ban screen" error={problem} hint="It works once and for 15 minutes. Join again to get a new one.">
          <TextInput value={code} onChange={setCode} className="code-input door-code" autoComplete="off" autoCapitalize="characters" spellCheck={false}
            maxLength={20} autoFocus />
        </Field>
        <Button type="submit" tone="primary" busy={busy}>Continue</Button>
      </form>
      <div className="stack gap-1 soft">
        <p>No code on your ban screen? Then ask the staff how to appeal.</p>
        <p>Muted, not banned? Type <code>/appeal</code> and your reason in the game's chat.</p>
      </div>
    </>
  );
}

/** Where to look for the code. What is typed below fills it in, so both can be compared. */
function BanScreen({ letters }: { letters: string }) {
  return (
    <div className="ban-screen" aria-hidden>
      <span className="ban-screen-title">- BANNED -</span>
      <span className="ban-screen-line" />
      <span className="ban-screen-line" data-short />
      <span className="ban-screen-code">
        Your code:{" "}
        <span className="ban-screen-letters">
          {Array.from({ length: LENGTH }, (_, index) => (
            <span key={index} data-typed={letters[index] ? true : undefined}>{letters[index] ?? "•"}</span>
          ))}
        </span>
      </span>
    </div>
  );
}

function Own({ punishments }: { punishments: OwnPunishment[] }) {
  const open = punishments.filter(({ appeal, notAppealable }) => !appeal && !notAppealable);
  const held = (mute: boolean) => punishments.some(({ active, type }) => active && (type === "MUTE") === mute);
  const leave = useAction(() => send<AppealPage>("/appeal/leave"), { then: show });
  return (
    <>
      {punishments.length ? (
        <ul className="own-punishments">
          {punishments.map((one) => <li key={one.id} className="stack gap-4"><One punishment={one} ready={open.length === 1} free={!held(one.type === "MUTE")} /></li>)}
        </ul>
      ) : <Empty title="Nothing to appeal">No ban or mute is in force on this account. You can join the server.</Empty>}
      <div className="stack gap-2 soft own-foot">
        <p>This browser remembers you for 30 days, so you can come back for the answer.</p>
        <div><Button small busy={leave.isPending} onClick={() => leave.mutate()}>Sign out</Button></div>
      </div>
    </>
  );
}

const STEPS = ["Your appeal", "With the staff", "Answer"];

/** `free` once nothing of this kind is in force any more, so an accepted appeal really means they can come back. */
function One({ punishment, ready, free }: { punishment: OwnPunishment; ready: boolean; free: boolean }) {
  const { id, type, reasons, startsAt, endsAt, active, appeal, notAppealable } = punishment;
  const [writing, setWriting] = useState(ready);
  return (
    <>
      <h2 className="row">{punishmentName(type)} <span className="muted">#{id}</span>{active ? <Tag tone="critical">In force</Tag> : <Tag tone="good">Over</Tag>}</h2>
      <Facts>
        <Fact label="For">{reasons.length ? reasons.join(", ") : "No reason given"}</Fact>
        <Fact label="Since"><When at={startsAt} /></Fact>
        {active ? <Fact label="Ends">{endsAt ? <><When at={endsAt} /> <span className="muted">(<Left until={endsAt} />)</span></> : type === "SECURITY_BAN" ? "When the review is done" : "Never"}</Fact> : null}
      </Facts>
      {!appeal && notAppealable ? <Note>{notAppealable}.</Note> : (
        <>
          {appeal || writing ? null : <div><Button onClick={() => setWriting(true)}>Appeal this {punishmentWord(type)}</Button></div>}
          <Reveal show={writing || appeal !== null} className="stack gap-4">
            <Steps names={STEPS} at={!appeal ? 0 : appeal.status === "OPEN" ? 1 : 2} label="How far your appeal is" />
            <Swap id={appeal?.status ?? "WRITING"} className="stack gap-4">
              {appeal ? <Sent appeal={appeal} next={free ? (type === "MUTE" ? "You can chat again." : "You can join again.") : null} />
                : <Write punishment={punishment} ready={ready} />}
            </Swap>
          </Reveal>
        </>
      )}
    </>
  );
}

function Sent({ appeal, next }: { appeal: OwnAppeal; next: string | null }) {
  const { status, text, reply, createdAt, decidedAt } = appeal;
  return (
    <>
      {status === "OPEN" ? (
        <Note><p className="strong">The staff have your appeal</p><p>You sent it <When at={createdAt} />. Their answer will show up here.</p></Note>
      ) : (
        <Note tone={status === "ACCEPTED" ? "good" : "critical"}>
          <p className="strong">{status === "ACCEPTED" ? "Your appeal was accepted" : "Your appeal was rejected"}</p>
          {decidedAt ? <p className="soft">Answered <When at={decidedAt} />{status === "ACCEPTED" && next ? `. ${next}` : null}</p> : null}
          {reply ? <blockquote className="quote">{reply}</blockquote> : null}
        </Note>
      )}
      <section className="stack gap-1">
        <h3>What you wrote</h3>
        <p className="prose soft">{text}</p>
      </section>
    </>
  );
}

const LEAST = 20;
const MOST = 2000;

function Write({ punishment, ready }: { punishment: OwnPunishment; ready: boolean }) {
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const what = punishmentWord(punishment.type);
  const submit = async () => {
    if (text.trim().length < LEAST) {
      setProblem(`Write at least ${LEAST} characters`);
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      show(await send<AppealPage>("/appeal/submit", { punishmentId: punishment.id, text: text.trim() }));
    } catch (error) {
      setProblem(explain(error));
      setBusy(false);
    }
  };
  return (
    <form className="stack gap-4" noValidate onSubmit={(event) => { event.preventDefault(); void submit(); }}>
      <Field label={`Why should your ${what} end?`} aside={`${text.length}/${MOST}`} error={problem}
        hint="Say what happened in your own words. You can send one appeal, so take your time.">
        <TextArea value={text} onChange={setText} rows={8} maxLength={MOST} autoFocus={!ready} className="appeal-area" />
      </Field>
      <Button type="submit" tone="primary" busy={busy}>Send appeal</Button>
    </form>
  );
}
