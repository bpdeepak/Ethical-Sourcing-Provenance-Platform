import { useId, type ReactNode } from "react";
import { useSession } from "@/auth/useSession";
import { cardClass } from "@/ui/controls";
import { formatWhen, shortId } from "@/ui/format";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { actionLabel } from "./actionLabel";
import { HISTORY_SIZE, useHistory } from "./queries";

type Props = {
  subjectType: string;
  subjectId: string;
  /** Older rows the page knows about and the action log does not. */
  children?: ReactNode;
};

/** What was done to one subject, newest first. Only officers may read the log. */
export function ActionHistory({ subjectType, subjectId, children }: Props) {
  const officer = useSession().user.roles.includes("officer");
  const { data, error, refetch } = useHistory(subjectType, subjectId, officer);
  const headingId = useId();
  if (!officer) return null;

  const rows = data?.content ?? [];
  return (
    <section className={`${cardClass} flex flex-col gap-3 p-5`} aria-labelledby={headingId}>
      <h2 id={headingId} className="font-medium">
        History
      </h2>
      {error && <ProblemNotice problem={error} onRetry={() => void refetch()} />}
      {data && rows.length === 0 && !children && (
        <p className="text-sm text-text-muted">Nothing recorded yet.</p>
      )}
      <ul className="divide-y divide-hairline">
        {rows.map((a) => (
          <HistoryRow
            key={a.eventId}
            label={actionLabel(a.action)}
            who={a.actorId === "system" ? "System" : (a.actorName ?? shortId(a.actorId))}
            at={a.occurredAt}
          />
        ))}
        {children}
      </ul>
      {data && data.page.totalElements > HISTORY_SIZE && (
        <p className="text-sm text-text-muted">Showing the latest {HISTORY_SIZE} entries.</p>
      )}
    </section>
  );
}

export function HistoryRow({ label, who, at }: { label: string; who: string; at: string }) {
  return (
    <li className="flex items-start justify-between gap-4 py-2 first:pt-0 last:pb-0">
      <div>
        <div>{label}</div>
        <div className="text-sm text-text-muted">{who}</div>
      </div>
      <time dateTime={at} className="text-sm whitespace-nowrap text-text-muted">
        {formatWhen(at)}
      </time>
    </li>
  );
}
