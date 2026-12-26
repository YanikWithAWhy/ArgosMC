import { useEffect, useState, type ReactNode } from "react";
import { isRouteErrorResponse, useRouteError } from "react-router";
import { explain } from "../core/http";
import { useSession } from "../core/session";
import { Button, ButtonLink } from "../kit/button";
import { Page } from "../kit/data";
import { Empty, Waiting } from "../kit/state";

export function Missing() {
  return (
    <Page title="This page does not exist" tab="Not found">
      <Empty title="The address may be old, or something was removed." action={<ButtonLink to="/" tone="primary">Open the overview</ButtonLink>} />
    </Page>
  );
}

/** A section the person's role does not open, for example after following a link from someone else. */
export function Closed({ name }: { name: string }) {
  const { me } = useSession();
  return (
    <Page title={name} tab={name}>
      <Empty title={`Your role ${me.role} does not open this page`} action={<ButtonLink to="/">Open the overview</ButtonLink>}>
        Someone who manages the team can change what your role may do.
      </Empty>
    </Page>
  );
}

/** A page that could not be shown. */
export function Broken() {
  const error = useRouteError();
  if (isRouteErrorResponse(error) && error.status === 404) {
    return <Missing />;
  }
  const outdated = error instanceof Error && /dynamically imported module|module script|Failed to fetch|Unable to preload/i.test(error.message);
  return outdated ? <Outdated /> : <Trouble title="This page could not be shown">{explain(error)}</Trouble>;
}

const RELOADED = "argos.reloaded";
const ONCE_PER = 60_000;
const LOOK_EVERY = 3000;

/** Whether the Console loaded itself again just now. Where nothing can be remembered it is left to the person. */
function justReloaded(): boolean {
  try {
    return Date.now() - Number(sessionStorage.getItem(RELOADED) ?? 0) < ONCE_PER;
  } catch {
    return true;
  }
}

/**
 * After an update of the Core the parts of the Console have new names, so an open one cannot find them any more. It loads
 * itself again, as soon as the Core is back, and only once: if that does not help, nothing will by itself.
 */
function Outdated() {
  const [tried] = useState(justReloaded);
  const [away, setAway] = useState(false);
  useEffect(() => {
    if (tried) {
      return;
    }
    let left = false;
    let timer = 0;
    const load = async () => {
      const there = await fetch("/", { cache: "no-store" }).then(({ ok }) => ok, () => false);
      if (left) {
        return;
      }
      if (there) {
        sessionStorage.setItem(RELOADED, String(Date.now()));
        window.location.reload();
      } else {
        setAway(true);
        timer = window.setTimeout(() => void load(), LOOK_EVERY);
      }
    };
    void load();
    return () => {
      left = true;
      window.clearTimeout(timer);
    };
  }, [tried]);
  if (tried) {
    return <Trouble title="The Console was updated">Load it again to use the new version.</Trouble>;
  }
  return (
    <div className="alone">
      {away ? (
        <div className="stack gap-2" role="status">
          <h1 className="page-title">Waiting for the Core</h1>
          <p className="soft">It does not answer right now, maybe because of an update. The Console goes on by itself once it is back.</p>
        </div>
      ) : <Waiting lines={3} label="Loading the new version" />}
    </div>
  );
}

function Trouble({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="alone">
      <div className="stack gap-4">
        <h1 className="page-title">{title}</h1>
        <p className="soft">{children}</p>
        <div className="line">
          <Button tone="primary" onClick={() => window.location.reload()}>Load again</Button>
          <Button onClick={() => window.location.assign("/")}>Open the overview</Button>
        </div>
      </div>
    </div>
  );
}
