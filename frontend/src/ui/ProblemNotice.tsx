import { CircleAlert } from "lucide-react";
import { ApiProblem } from "@/api/problem";

type Props = { problem: unknown; onRetry?: () => void };

/** Generic rendering of any API problem: title, detail, reasons, retry hint. */
export function ProblemNotice({ problem, onRetry }: Props) {
  const p = problem instanceof ApiProblem ? problem : undefined;
  const title = p?.title ?? "Something went wrong";
  const detail = p ? p.detail : problem instanceof Error ? problem.message : undefined;
  return (
    <div
      role="alert"
      className="flex flex-col gap-2 rounded-inner bg-bg-sunken px-4 py-3 text-sm text-text-2"
    >
      <div className="flex items-center gap-2 font-medium text-negative">
        <CircleAlert className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
        <span>{title}</span>
      </div>
      {detail && detail !== title && <p>{detail}</p>}
      {p?.reasons && p.reasons.length > 0 && (
        <ul className="list-disc pl-5">
          {p.reasons.map((r) => (
            <li key={r}>{r}</li>
          ))}
        </ul>
      )}
      {p?.retryAfterSeconds !== undefined && (
        <p className="text-text-muted">
          Try again in {p.retryAfterSeconds} {p.retryAfterSeconds === 1 ? "second" : "seconds"}.
        </p>
      )}
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="h-8 w-fit rounded-control px-3 font-medium text-text shadow-[inset_0_0_0_1px_var(--hairline-strong)] hover:bg-muted"
        >
          Retry
        </button>
      )}
    </div>
  );
}
