import { Check, Circle, X } from "lucide-react";
import { Turn } from "./motion";

// What the Core asks of a new password. How easy it is to guess only the Core can tell, once it is sent.

const LEAST = 12;

export const PASSWORD_HINT = "A few unrelated words are easier to remember than symbols.";

const holds = (password: string, name: string) => name !== "" && password.toLowerCase().includes(name.toLowerCase());

/** What is wrong with a new password, for the field it is typed in and for the one it is repeated in. */
export function wrongPassword(name: string, password: string, again: string): [string | null, string | null] {
  const wrong = password.length < LEAST ? `Use at least ${LEAST} characters` : holds(password, name) ? "Leave your Minecraft name out of it" : null;
  return [wrong, wrong || password === again ? null : "The two passwords are not the same"];
}

const LOOKS = { met: [Check, "tone-good", ", done"], open: [Circle, "muted", ""], broken: [X, "tone-critical", ", not so"] } as const;

/** The same as a list that ticks itself off while someone types, and says at once where typing on does not help. */
export function PasswordRules({ name, password, again }: { name: string; password: string; again: string }) {
  const rules: [string, keyof typeof LOOKS][] = [
    [`At least ${LEAST} characters`, password.length >= LEAST ? "met" : "open"],
    ["Without your Minecraft name", holds(password, name) ? "broken" : password ? "met" : "open"],
    ["The same in both fields", password && password === again ? "met" : password.startsWith(again) ? "open" : "broken"],
  ];
  return (
    <ul className="stack gap-1" aria-label="What the password needs">
      {rules.map(([rule, standing]) => {
        const [Icon, tone, said] = LOOKS[standing];
        return (
          <li key={rule} className={`row small ${standing === "open" ? "muted" : ""}`}>
            <Turn id={standing}><Icon size={16} className={tone} /></Turn><span>{rule}<span className="sr-only">{said}</span></span>
          </li>
        );
      })}
    </ul>
  );
}
