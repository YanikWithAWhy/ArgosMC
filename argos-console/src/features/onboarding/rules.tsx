import { Pencil, Plus } from "lucide-react";
import { useState } from "react";
import type { Reason } from "../../core/contract";
import { change } from "../../core/http";
import { useProof } from "../../core/proof";
import { keyOf, queries, useAction, useCore } from "../../core/query";
import { Button, IconButton } from "../../kit/button";
import { Panel } from "../../kit/data";
import { Toggle } from "../../kit/field";
import { Sheet } from "../../kit/overlay";
import { Loaded } from "../../kit/state";
import { Editor, Levels } from "../catalog";
import { StepHead } from "./guide";

/** The catalogue comes filled, so this is about what does not fit this server. */
export function CheckRules({ back, next, busy }: { back: () => void; next: () => void; busy: boolean }) {
  const query = useCore<Reason[]>("/catalog");
  const [editing, setEditing] = useState<Reason | "new" | null>(null);
  const [open, setOpen] = useState(false);
  const edit = (which: Reason | "new") => { setEditing(which); setOpen(true); };
  return (
    <div className="stack gap-5">
      <StepHead title="What do offences cost?">
        These rules are in use already. The first offence gets the first punishment, the next one the second, and so on. Switch off what you do not need and change what does not fit.
      </StepHead>
      <Loaded query={query} lines={10}>
        {(all) => (
          <Panel flush>
            <ul className="entries">
              {/* In the order of the catalogue, so a rule stays where it is when it is switched off. */}
              {all.toSorted((a, b) => a.sortOrder - b.sortOrder || a.code.localeCompare(b.code)).map((reason) => (
                <Rule key={reason.id} reason={reason} edit={() => edit(reason)} />
              ))}
            </ul>
          </Panel>
        )}
      </Loaded>
      <div><Button icon={Plus} onClick={() => edit("new")}>Add a rule</Button></div>
      <div className="line guide-actions">
        <Button tone="primary" busy={busy} onClick={next}>Finish setup</Button>
        <Button tone="quiet" onClick={back}>Back</Button>
      </div>
      <Sheet wide open={open} onClose={() => setOpen(false)} title={editing === "new" ? "Add a rule" : `Change ${editing?.name ?? ""}`}>
        {editing ? <Editor key={editing === "new" ? "new" : editing.id} reason={editing === "new" ? null : editing} last={query.data?.at(-1)?.sortOrder ?? 0} onDone={() => setOpen(false)} /> : null}
      </Sheet>
    </div>
  );
}

function Rule({ reason, edit }: { reason: Reason; edit: () => void }) {
  const { recent } = useProof();
  const { id, name, description, active } = reason;
  const flip = useAction((on: boolean) => recent(`Switch ${name} ${on ? "on" : "off"}`, () => change<Reason[]>(`/catalog/${id}`, { ...reason, active: on })), {
    then: (all) => queries.setQueryData(keyOf("/catalog"), all),
  });
  return (
    <li className="entry rule-entry" data-off={!active || undefined}>
      <Toggle checked={flip.isPending ? flip.variables : active} disabled={flip.isPending} onChange={(on) => flip.mutate(on)} label={name} hint={description} />
      <Levels levels={reason.levels} />
      <IconButton label={`Change ${name}`} icon={Pencil} onClick={edit} />
    </li>
  );
}
