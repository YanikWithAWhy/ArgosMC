import type { ReactNode } from "react";
import type { Role } from "../../core/contract";
import { Note } from "../../kit/state";

/**
 * What nodes can give at most, wherever the nodes of the roles are shown.
 *
 * @param roles most senior first
 * @param team the words for the Team page, as a link where someone is signed in who can go there
 */
export function StarNote({ roles, team = "Team page" }: { roles: Role[]; team?: ReactNode }) {
  const highest = roles.find(({ owner }) => !owner);
  return (
    <Note>
      {highest ? <>Whoever has <code>*</code> in game counts as {highest.name}, the highest role below Manager. </> : null}
      Manager has no node: only Managers give and take that role, on the {team}.
    </Note>
  );
}
