import { ChevronRight } from "lucide-react";
import { Link } from "react-router";
import { ButtonLink } from "../../kit/button";
import { Panel } from "../../kit/data";
import { StepHead } from "./guide";

const LATER = [
  { to: "/manage/panoptes", name: "Chat and command rules", about: "Panoptes only watches so far. Look at what it finds, then let the rules you trust act." },
  { to: "/manage/notifications", name: "Discord", about: "Send critical cases and lost servers to a channel." },
  { to: "/account", name: "A passkey", about: "Sign in with your fingerprint or face, without password and code." },
  { to: "/manage/servers", name: "More servers", about: "Every server you open later needs a token of its own." },
];

export function Ready({ name }: { name: string }) {
  return (
    <div className="stack gap-5">
      <StepHead title="Argos is ready">Reports and anticheat flags open cases from now on, {name}. They wait for you on the overview.</StepHead>
      <div className="guide-actions"><ButtonLink tone="primary" to="/">Open the Console</ButtonLink></div>
      <Panel flush title="When you have time">
        <ul className="entries">
          {LATER.map(({ to, name: title, about }) => (
            <li key={to} className="entry entry-link">
              <Link to={to} className="entry-main">
                <span className="grow"><span className="strong">{title}</span><span className="small muted pick-detail">{about}</span></span>
                <ChevronRight size={16} className="muted" aria-hidden />
              </Link>
            </li>
          ))}
        </ul>
      </Panel>
    </div>
  );
}
