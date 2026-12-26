import type { Block, Reason, RuleAction } from "../../core/contract";
import { plural } from "../../core/words";
import { actionText, capital, checkText, deedOf, firstSteps, stepsIn } from "./model";

const MOST = 10;

/** What a rule does, as the same tree as in its editor, only to read. The end of a long one is left to the rule itself. */
export function RuleTree({ blocks, reasons }: { blocks: Block[]; reasons?: Reason[] }) {
  const [shown] = firstSteps(blocks, MOST);
  const more = stepsIn(blocks) - stepsIn(shown);
  return (
    <div className="tree">
      {blocks.length ? <Limbs blocks={shown} reasons={reasons} /> : <p className="muted">Does nothing yet</p>}
      {more ? <p className="muted">and {plural(more, "more step")}</p> : null}
    </div>
  );
}

function Limbs({ blocks, reasons }: { blocks: Block[]; reasons?: Reason[] }) {
  // Actions that follow each other share a line.
  const parts: (Block | RuleAction[])[] = [];
  for (const block of blocks) {
    const last = parts.at(-1);
    if (!block.do) {
      parts.push(block);
    } else if (Array.isArray(last)) {
      last.push(block.do);
    } else {
      parts.push([block.do]);
    }
  }
  return (
    <ul className="limbs">
      {parts.map((part, index) => Array.isArray(part) ? (
        <li key={index} className="limb-deeds">
          {part.map((action, at) => {
            const { icon: Icon, punishes } = deedOf(action.type);
            return <span key={at} className="limb-deed"><Icon size={14} className={punishes ? "tone-critical" : "muted"} aria-hidden />{capital(actionText(action, reasons))}</span>;
          })}
        </li>
      ) : (
        <li key={index} className="limb">
          <p><span className="branch-word">If</span> {part.if ? checkText(part.if) : null}</p>
          {part.then?.length ? <div className="limb-way"><span className="branch-word">then</span><Limbs blocks={part.then} reasons={reasons} /></div> : null}
          {part.else?.length ? <div className="limb-way"><span className="branch-word">otherwise</span><Limbs blocks={part.else} reasons={reasons} /></div> : null}
        </li>
      ))}
    </ul>
  );
}
