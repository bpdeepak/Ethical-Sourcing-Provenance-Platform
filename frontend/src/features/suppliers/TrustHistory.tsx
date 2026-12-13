import { cardClass } from "@/ui/controls";
import { formatDay } from "@/ui/format";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { causeLabel } from "./model";
import { useTrustHistory } from "./queries";

const signed = (n: number) => (n >= 0 ? `+${n}` : `−${Math.abs(n)}`);

export function TrustHistory({ supplierId }: { supplierId: string }) {
  const { data, error, refetch } = useTrustHistory(supplierId);
  return (
    <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="history-h">
      <h2 id="history-h" className="text-md leading-6 font-medium">
        Trust history
      </h2>
      {error && <ProblemNotice problem={error} onRetry={() => void refetch()} />}
      {data?.length === 0 && <p className="text-text-2">No score changes yet.</p>}
      <ul>
        {data?.map((c) => (
          <li
            key={c.id}
            className="flex flex-col gap-1 border-t border-hairline py-3 first:border-0 first:pt-0"
          >
            <div className="flex justify-between gap-4">
              <span className="font-medium">{causeLabel[c.cause]}</span>
              <span className="text-sm text-text-muted">{formatDay(c.createdAt)}</span>
            </div>
            <span className="font-mono text-sm">
              {c.previousScore} &rarr; {c.newScore}{" "}
              <span className="text-text-muted">({signed(c.delta)})</span>
            </span>
            <span className="text-sm text-text-2">{c.reason}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}
