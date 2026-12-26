import { useQuery } from "@tanstack/react-query";
import { Fingerprint, KeyRound, LogOut, Plus, Trash2 } from "lucide-react";
import { useState, type ReactNode } from "react";
import { NavLink } from "react-router";
import type { Account, Passkey } from "../../core/contract";
import { remove, send } from "../../core/http";
import { addPasskey, passkeys, passkeysWork } from "../../core/passkey";
import { useProof } from "../../core/proof";
import { keyOf, useAction, useCore } from "../../core/query";
import { Ago, When } from "../../core/time";
import { plural } from "../../core/words";
import { useAsk } from "../../kit/ask";
import { Button, IconButton } from "../../kit/button";
import { BackupCodes } from "../../kit/codes";
import { Page, Panel, Tag } from "../../kit/data";
import { Field, PasswordInput, TextInput } from "../../kit/field";
import { AnimatePresence, m, settle } from "../../kit/motion";
import { PASSWORD_HINT, PasswordRules, wrongPassword } from "../../kit/password";
import { Modal } from "../../kit/overlay";
import { Empty, Loaded, Note } from "../../kit/state";

/** The three pages about oneself, with the way between them. */
export function AccountFrame({ title, about, children }: { title: string; about: string; children: ReactNode }) {
  return (
    <Page narrow title={title} tab={title} about={about}>
      <nav className="places" aria-label="Your account">
        <NavLink end to="/account" className="place">Security</NavLink>
        <NavLink to="/account/appearance" className="place">Appearance</NavLink>
        <NavLink to="/account/news" className="place">Messages</NavLink>
      </nav>
      {children}
    </Page>
  );
}

export function AccountPage() {
  const query = useCore<Account>("/account");
  return (
    <AccountFrame title="Account and security" about="How you sign in, and where you are signed in.">
      <Loaded query={query} lines={9}>
        {(account) => (
          <div className="stack gap-4">
            <Password name={account.name} />
            <Passkeys />
            <Codes account={account} />
            <Logins sessions={account.sessions} />
          </div>
        )}
      </Loaded>
    </AccountFrame>
  );
}

function Password({ name }: { name: string }) {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [again, setAgain] = useState("");
  const [tried, setTried] = useState(false);
  const [wrong, differs] = tried ? wrongPassword(name, next, again) : [null, null];
  const save = useAction(() => send("/account/password", { current, next }), {
    done: "Password changed, other logins are ended", refresh: ["/account"], then: () => { setCurrent(""); setNext(""); setAgain(""); setTried(false); },
  });
  return (
    <Panel title="Password">
      <form className="stack gap-4" noValidate onSubmit={(event) => {
        event.preventDefault();
        setTried(true);
        if (current && wrongPassword(name, next, again).every((problem) => problem === null)) {
          save.mutate();
        }
      }}>
        <input type="text" autoComplete="username" value={name} readOnly hidden />
        <Field label="Current password" error={tried && !current ? "Enter your current password" : null}><PasswordInput value={current} onChange={setCurrent} autoComplete="current-password" maxLength={256} /></Field>
        <div className="pair">
          <Field label="New password" hint={PASSWORD_HINT} error={wrong}><PasswordInput value={next} onChange={setNext} autoComplete="new-password" maxLength={256} /></Field>
          <Field label="New password again" error={differs}><PasswordInput value={again} onChange={setAgain} autoComplete="new-password" maxLength={256} /></Field>
        </div>
        <PasswordRules name={name} password={next} again={again} />
        <div><Button type="submit" tone="primary" busy={save.isPending}>Change password</Button></div>
      </form>
    </Panel>
  );
}

function Passkeys() {
  const query = useQuery({ queryKey: keyOf("/account/passkeys"), queryFn: passkeys });
  const { recent } = useProof();
  const ask = useAsk();
  const [adding, setAdding] = useState(false);
  const [name, setName] = useState("");
  const add = useAction(() => recent("Add a passkey", () => addPasskey(name.trim())), { done: "Passkey added", refresh: ["/account"], then: () => { setAdding(false); setName(""); } });
  const drop = useAction(async (passkey: Passkey) => {
    await ask({ title: `Remove ${passkey.name}?`, body: "You can no longer sign in with it. Delete it on the device as well.", action: "Remove passkey", danger: true });
    return recent("Remove a passkey", () => remove(`/account/passkeys/${passkey.id}`));
  }, { done: "Passkey removed", refresh: ["/account"] });
  return (
    <Panel title="Passkeys" actions={passkeysWork ? <Button small icon={Plus} onClick={() => setAdding(true)}>Add passkey</Button> : null}>
      <div className="stack gap-3">
        <p className="soft">Sign in with your fingerprint, face or security key instead of password and code. Fake login pages cannot steal it.</p>
        {passkeysWork ? null : <Note>This browser or address does not support passkeys. They need https.</Note>}
        <Loaded query={query} lines={2}>
          {(list) => list.length ? (
            <ul className="pick-list">
              <AnimatePresence initial={false}>
                {list.map((passkey) => (
                  <m.li key={passkey.id} layout="position" exit={{ opacity: 0 }} transition={settle} className="row pick-row">
                    <Fingerprint size={18} className="muted" aria-hidden />
                    <span className="grow"><span className="strong">{passkey.name}</span><span className="small muted pick-detail">Added <Ago at={passkey.createdAt} />, {passkey.lastUsedAt ? <>last used <Ago at={passkey.lastUsedAt} /></> : "not used yet"}</span></span>
                    <IconButton label={`Remove ${passkey.name}`} icon={Trash2} busy={drop.isPending && drop.variables.id === passkey.id} onClick={() => drop.mutate(passkey)} />
                  </m.li>
                ))}
              </AnimatePresence>
            </ul>
          ) : <p className="muted">You have none yet.</p>}
        </Loaded>
      </div>
      <Modal open={adding} onClose={() => setAdding(false)} title="Add a passkey" onSubmit={() => name.trim() && add.mutate()}
        footer={<><Button onClick={() => setAdding(false)}>Cancel</Button><Button type="submit" tone="primary" busy={add.isPending} disabled={!name.trim()}>Continue</Button></>}>
        <Field label="Name" hint="So you recognise it later. Your browser asks for the rest."><TextInput value={name} onChange={setName} maxLength={64} placeholder="Phone" autoFocus /></Field>
      </Modal>
    </Panel>
  );
}

function Codes({ account }: { account: Account }) {
  const { recent } = useProof();
  const ask = useAsk();
  const [codes, setCodes] = useState<string[]>([]);
  const [open, setOpen] = useState(false);
  const make = useAction(async () => {
    if (account.backupCodesLeft > 0) {
      await ask({ title: "Make new backup codes?", body: "The old ones stop working.", action: "Make new codes" });
    }
    return recent("Make new backup codes", () => send<{ codes: string[] }>("/account/backup-codes"));
  }, { refresh: ["/account"], then: ({ codes: fresh }) => { setCodes(fresh); setOpen(true); } });
  return (
    <Panel title="Backup codes" actions={<Button small icon={KeyRound} busy={make.isPending} onClick={() => make.mutate()}>Make new codes</Button>}>
      <p className={account.backupCodesLeft < 3 ? "tone-high strong" : "soft"}>{account.backupCodesLeft ? `${plural(account.backupCodesLeft, "code")} left.` : "No codes left."}</p>
      <p className="muted">Each one works once in place of the code from your app, for when you lose your phone.</p>
      <Modal open={open} onClose={() => setOpen(false)} title="Your new backup codes" description="Shown only this once. Keep them where you find them without your phone."
        footer={<Button tone="primary" onClick={() => setOpen(false)}>I have saved them</Button>}>
        <BackupCodes codes={codes} name={account.name} />
      </Modal>
    </Panel>
  );
}

/** "Firefox on Windows": enough to recognise one's own device. */
function device(agent: string | null): string {
  if (!agent) {
    return "Unknown device";
  }
  const browser = [["Edg", "Edge"], ["OPR", "Opera"], ["Firefox", "Firefox"], ["Chrome", "Chrome"], ["Safari", "Safari"]].find(([key]) => agent.includes(key!))?.[1] ?? "A browser";
  const system = [["Windows", "Windows"], ["Android", "Android"], ["iPhone", "iPhone"], ["iPad", "iPad"], ["Mac OS", "Mac"], ["CrOS", "ChromeOS"], ["Linux", "Linux"]].find(([key]) => agent.includes(key!))?.[1];
  return system ? `${browser} on ${system}` : browser;
}

function Logins({ sessions }: { sessions: Account["sessions"] }) {
  const end = useAction((id: string) => remove(`/account/sessions/${encodeURIComponent(id)}`), { done: "Login ended", refresh: ["/account"] });
  const others = useAction(() => send<{ sessions: number }>("/account/sessions/end-others"), { done: ({ sessions: count }) => `${plural(count, "login")} ended`, refresh: ["/account"] });
  return (
    <Panel title="Where you are signed in" actions={sessions.length > 1 ? <Button small icon={LogOut} busy={others.isPending} onClick={() => others.mutate()}>End all others</Button> : null}>
      {sessions.length ? (
        <ul className="pick-list">
          <AnimatePresence initial={false}>
            {sessions.map((session) => (
              <m.li key={session.id} layout="position" exit={{ opacity: 0, x: 16 }} transition={settle} className="row pick-row">
                <span className="grow"><span className="strong">{device(session.userAgent)}</span> {session.current ? <Tag tone="good">This one</Tag> : null}
                  <span className="small muted pick-detail">Since <When at={session.createdAt} />, {session.current ? "active now" : <>last active <Ago at={session.lastSeenAt} /></>}</span></span>
                {session.current ? null : <Button small busy={end.isPending && end.variables === session.id} onClick={() => end.mutate(session.id)}>End login</Button>}
              </m.li>
            ))}
          </AnimatePresence>
        </ul>
      ) : <Empty title="No logins" />}
    </Panel>
  );
}
