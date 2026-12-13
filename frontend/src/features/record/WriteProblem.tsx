import { CircleAlert } from "lucide-react";
import { ApiProblem } from "@/api/problem";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { reasonText } from "./reasons";

type Props = { problem: ApiProblem; materials?: string[] };

/** Inline outcome of a failed write; the form above keeps its input so a retry is one click. */
export function WriteProblem({ problem, materials }: Props) {
  if (problem.status === 503) {
    const wait = problem.retryAfterSeconds;
    const retry = `try again ${wait === undefined ? "shortly" : `in ${wait} s`}`;
    return (
      <Notice title={`${unavailableTitle(problem.type)}, ${retry}`}>Your input is kept.</Notice>
    );
  }
  if (problem.status === 404) {
    return <Notice title="Asset not found">It does not exist, or you cannot see it.</Notice>;
  }
  if (problem.status === 422 && problem.reasons?.length) {
    return (
      <Notice title="Not eligible to record this">
        <ul className="list-disc pl-5">
          {problem.reasons.map((r) => (
            <li key={r}>{reasonText(r, materials)}</li>
          ))}
        </ul>
        <p className="mt-2 text-text-muted">Your input is kept. Fix the cause and submit again.</p>
      </Notice>
    );
  }
  return <ProblemNotice problem={problem} />;
}

function unavailableTitle(type: string) {
  if (type.endsWith("/supplier-unavailable")) return "Compliance check unavailable";
  if (type.endsWith("/trace-timeout")) return "The trace took too long";
  if (type.endsWith("/upstream-unavailable")) return "The ledger service is unavailable";
  return "Service temporarily unavailable";
}

function Notice({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div
      role="alert"
      className="flex flex-col gap-1 rounded-inner bg-bg-sunken px-4 py-3 text-sm text-text-2"
    >
      <div className="flex items-center gap-2 font-medium text-negative">
        <CircleAlert className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
        <span>{title}</span>
      </div>
      <div>{children}</div>
    </div>
  );
}
