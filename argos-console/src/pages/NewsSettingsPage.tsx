import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Bell, BellOff } from "lucide-react";
import { Link } from "react-router";
import { del, get, put } from "../api/client";
import type { Permission } from "../api/types";
import { STATUS_NAMES } from "../lib/format";
import { useSession } from "../session/session";
import { ErrorNote, Loading, Section, When } from "../ui/bits";
import { Button } from "../ui/Button";
import { Toggle } from "../ui/Toggle";

interface Settings {
  topics: string[];
  muted: string[];
}

interface Followed {
  caseId: number;
  player: string;
  status: keyof typeof STATUS_NAMES;
  since: string;
}

const SETTINGS_KEY = ["inbox", "settings"] as const;
const FOLLOWING_KEY = ["inbox", "following"] as const;

interface Topic {
  topic: string;
  label: string;
  hint: string;
  /** Shown only with this permission */
  needs?: Permission;
}

interface Group {
  title: string;
  description: string;
  /** The group is shown with any of these, or always without */
  needs?: Permission[];
  topics: Topic[];
}

/** What the bell can tell, in the order of how close it is to one's own work. */
const GROUPS: Group[] = [
  {
    title: "Your cases",
    description: "Cases you have.",
    needs: ["cases.take"],
    topics: [
      { topic: "case.assigned", label: "Given to you", hint: "Someone hands a case to you." },
      { topic: "case.taken_over", label: "Taken over or handed on",
        hint: "Someone takes over your case or gives it to someone else." },
      { topic: "own.report", label: "New reports", hint: "A player reports the player of your case." },
      { topic: "own.note", label: "Notes", hint: "Someone writes a note on your case." },
      { topic: "own.verdict", label: "Closed by someone else",
        hint: "Someone else gives the verdict on your case, e.g. after reviewing it." },
      { topic: "own.reopened", label: "Verdict changed", hint: "Someone reopens your case to change its verdict." },
    ],
  },
  {
    title: "Cases you follow",
    description: "Follow any case with Follow in its bar to hear about it without having it.",
    topics: [
      { topic: "followed.report", label: "New reports", hint: "A player reports the player of the case." },
      { topic: "followed.note", label: "Notes", hint: "Someone writes a note on the case." },
      { topic: "followed.verdict", label: "Verdicts", hint: "Someone closes the case." },
      { topic: "followed.reopened", label: "Verdict changed", hint: "Someone reopens the case to change its verdict." },
    ],
  },
  {
    title: "Second approval",
    description: "Permanent bans that need a second person.",
    needs: ["punish.permanent"],
    topics: [
      { topic: "review.request", label: "Verdicts to review",
        hint: "A permanent ban waits for someone of your rank to take the case and review it." },
      { topic: "review.answer", label: "Answers to your verdicts", needs: "cases.decide",
        hint: "Your permanent ban was approved, or declined with a reason." },
    ],
  },
  {
    title: "Ban waves",
    description: "Verdicts carried out together.",
    needs: ["cases.decide"],
    topics: [{ topic: "wave.done", label: "Your verdict carried out", hint: "A ban wave carried out a verdict of yours." }],
  },
  {
    title: "Appeals",
    description: "Players who want a punishment lifted.",
    needs: ["appeals.decide"],
    topics: [{ topic: "appeal.new", label: "New appeals", hint: "A player appeals a punishment." }],
  },
  {
    title: "Staff",
    description: "Console accounts.",
    needs: ["staff.manage"],
    topics: [{ topic: "access.request", label: "Console access requests",
      hint: "A staff member set up a Console account and waits for approval." }],
  },
];

/**
 * What the bell in the bar tells: every kind of news on its own switch, grouped by how close it is to one's work,
 * and the cases one follows. Each switch applies right away.
 */
export default function NewsSettingsPage() {
  const { can } = useSession();
  const client = useQueryClient();
  const settings = useQuery({ queryKey: SETTINGS_KEY, queryFn: () => get<Settings>("/inbox/settings") });
  const save = useMutation({
    mutationFn: (muted: string[]) => put<Settings>("/inbox/settings", { muted }),
    onMutate: (muted) => {
      const before = client.getQueryData<Settings>(SETTINGS_KEY);
      if (before) {
        client.setQueryData(SETTINGS_KEY, { ...before, muted });
      }
      return before;
    },
    onError: (_error, _muted, before) => client.setQueryData(SETTINGS_KEY, before),
    onSuccess: (saved) => client.setQueryData(SETTINGS_KEY, saved),
  });
  const muted = new Set(settings.data?.muted ?? []);
  const set = (topics: string[], on: boolean) => {
    const next = new Set(muted);
    topics.forEach((topic) => (on ? next.delete(topic) : next.add(topic)));
    save.mutate([...next]);
  };
  const groups = GROUPS
    .map((group) => ({ ...group, topics: group.topics.filter((topic) => !topic.needs || can(topic.needs)) }))
    .filter((group) => group.topics.length > 0 && (!group.needs || group.needs.some((permission) => can(permission))));

  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-8 px-4 pb-16 pt-6">
      <div className="flex flex-col gap-1">
        <h1>News</h1>
        <p className="text-ink-2">
          Choose which news the bell in the bar shows you. Each switch applies right away, and you never get news
          about what you did yourself.
        </p>
      </div>
      {settings.isPending ? <Loading /> : settings.isError ? <ErrorNote error={settings.error} /> : (
        <div className="flex flex-col gap-8">
          {groups.map((group) => {
            const topics = group.topics.map((topic) => topic.topic);
            const allOn = topics.every((topic) => !muted.has(topic));
            return (
              <Section key={group.title} title={group.title} description={group.description}
                actions={group.topics.length > 1 ? (
                  <button type="button" className="text-[0.8125rem] text-teal hover:underline"
                    onClick={() => set(topics, !allOn)}>
                    {allOn ? "Turn all off" : "Turn all on"}
                  </button>
                ) : null}>
                <div className="flex flex-col">
                  {group.topics.map((topic) => (
                    <Toggle key={topic.topic} label={topic.label} hint={topic.hint} on={!muted.has(topic.topic)}
                      onChange={(on) => set([topic.topic], on)} />
                  ))}
                </div>
                {group.title === "Cases you follow" ? <FollowedCases /> : null}
              </Section>
            );
          })}
          {save.isError ? <ErrorNote error={save.error} /> : null}
        </div>
      )}
    </div>
  );
}

/** The cases one follows, each with a way to stop. */
function FollowedCases() {
  const client = useQueryClient();
  const following = useQuery({ queryKey: FOLLOWING_KEY, queryFn: () => get<Followed[]>("/inbox/following") });
  const unfollow = useMutation({
    mutationFn: (caseId: number) => del(`/cases/${caseId}/follow`),
    onSuccess: () => void client.invalidateQueries({ queryKey: FOLLOWING_KEY }),
  });
  if (following.isPending) {
    return <Loading />;
  }
  if (following.isError) {
    return <ErrorNote error={following.error} />;
  }
  return (
    <div className="flex flex-col gap-2 rounded-lg border border-line p-3">
      <p className="flex items-center gap-2 text-[0.8125rem] font-medium text-ink-2">
        <Bell aria-hidden className="size-4" /> You follow {following.data.length === 1 ? "one case"
          : `${following.data.length} cases`}
      </p>
      {following.data.length === 0 ? (
        <p className="text-[0.875rem] text-ink-3">None yet.</p>
      ) : (
        <ul className="m-0 flex list-none flex-col gap-1 p-0">
          {following.data.map((followed) => (
            <li key={followed.caseId} className="flex flex-wrap items-center justify-between gap-2">
              <span className="flex flex-wrap items-center gap-x-2 text-[0.875rem]">
                <Link to={`/cases/${followed.caseId}`} className="font-medium">Case #{followed.caseId}</Link>
                <span>{followed.player}</span>
                <span className="text-ink-3">{STATUS_NAMES[followed.status] ?? followed.status}, since{" "}
                  <When at={followed.since} /></span>
              </span>
              <Button size="sm" variant="quiet" icon={<BellOff aria-hidden className="size-4" />}
                pending={unfollow.isPending && unfollow.variables === followed.caseId}
                onClick={() => unfollow.mutate(followed.caseId)}>Unfollow</Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
