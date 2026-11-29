import { ImagePlus, Link2 } from "lucide-react";
import { useState, type ReactNode } from "react";
import type { Evidence } from "../../api/types";
import { useSession } from "../../session/session";
import { EmptyLine, ErrorNote, Loading, Section } from "../../ui/bits";
import { Button } from "../../ui/Button";
import { RecordingList, type BlackboxSummary } from "./BlackboxSection";
import { AddEvidenceDialog, EvidenceList } from "./EvidenceSection";

/** One of the two kinds of things to watch, with its own small heading. */
function Group({ title, hint, children }: { title: string; hint: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-col">
        <h3 className="text-[0.9375rem] font-semibold">{title}</h3>
        <p className="text-[0.8125rem] text-ink-3">{hint}</p>
      </div>
      {children}
    </div>
  );
}

/**
 * What staff can watch for themselves: the blackbox recordings of the minute before each flag or report, to replay
 * in game, and the screenshots and clips the team added.
 */
export function CaseMedia({ caseId, open, recordings, evidence }: {
  caseId: number;
  open: boolean;
  recordings: { isPending: boolean; error: unknown; data: BlackboxSummary[] | undefined };
  evidence: { isPending: boolean; error: unknown; data: Evidence[] | undefined };
}) {
  const { can } = useSession();
  const [adding, setAdding] = useState<"image" | "link" | null>(null);
  const mayAdd = open && can("evidence.add");
  const recorded = recordings.data ?? [];
  const added = evidence.data ?? [];
  return (
    <Section title="Watch it yourself" count={recorded.length + added.length} id="case-media"
      actions={mayAdd ? (
        <span className="flex flex-wrap gap-1">
          <Button size="sm" variant="quiet" icon={<ImagePlus aria-hidden className="size-4" />}
            onClick={() => setAdding("image")}>Add screenshot</Button>
          <Button size="sm" variant="quiet" icon={<Link2 aria-hidden className="size-4" />}
            onClick={() => setAdding("link")}>Add clip</Button>
        </span>
      ) : undefined}>
      <div className="flex flex-col gap-5">
        <Group title="Recordings in game"
          hint="The minute before a flag or report. Prepare it on the server you are on, then watch it there with everyone who was nearby.">
          {recordings.isPending ? <Loading /> : recordings.error ? <ErrorNote error={recordings.error} />
            : recorded.length === 0 ? <EmptyLine>No recordings around this case.</EmptyLine>
            : <RecordingList items={recorded} />}
        </Group>
        <Group title="Screenshots and clips" hint="Added by the team, e.g. a screenshot from the reporter.">
          {evidence.isPending ? <Loading /> : evidence.error ? <ErrorNote error={evidence.error} />
            : added.length === 0 ? <EmptyLine>None added yet.</EmptyLine>
            : <EvidenceList caseId={caseId} items={added} />}
        </Group>
      </div>
      {adding ? <AddEvidenceDialog caseId={caseId} kind={adding} onClose={() => setAdding(null)} /> : null}
    </Section>
  );
}
