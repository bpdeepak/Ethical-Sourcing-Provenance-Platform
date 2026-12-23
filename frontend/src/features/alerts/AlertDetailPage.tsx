import { Link } from "@tanstack/react-router";
import { ActionHistory, HistoryRow } from "@/features/actions/ActionHistory";
import { cardClass } from "@/ui/controls";
import { formatWhen } from "@/ui/format";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { SeverityBadge } from "@/ui/SeverityBadge";
import { StatusBadge } from "@/ui/StatusBadge";
import { AlertActions } from "./AlertActions";
import { AffectedBatches, Evidence } from "./Evidence";
import { useAlert } from "./queries";

export function AlertDetailPage({ alertId }: { alertId: string }) {
  const { data: alert, error, refetch } = useAlert(alertId);
  const notice = error && <ProblemNotice problem={error} onRetry={() => void refetch()} />;
  if (!alert) return notice || <p className="text-text-muted">Loading alert…</p>;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">{alert.title}</h1>
        <div className="mt-1 flex flex-wrap items-center gap-4 text-text-2">
          <SeverityBadge severity={alert.severity} />
          <StatusBadge status={alert.status} />
          <Link
            to="/suppliers/$supplierId"
            params={{ supplierId: alert.supplierId }}
            className="font-medium text-accent-ink hover:underline"
          >
            {alert.supplierName}{" "}
            <span className="font-mono text-sm text-text-muted">{alert.supplierId}</span>
          </Link>
          <span>Raised {formatWhen(alert.raisedAt)}</span>
        </div>
      </div>
      {notice}
      <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_344px]">
        <div className="flex flex-col gap-6">
          <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="happened">
            <h2 id="happened" className="font-medium">
              What happened
            </h2>
            {(alert.violations ?? []).map((v) => (
              <div
                key={v.id}
                className="flex flex-col gap-2 border-hairline not-first-of-type:border-t not-first-of-type:pt-4"
              >
                <time dateTime={v.occurredAt} className="text-sm text-text-muted">
                  {formatWhen(v.occurredAt)}
                </time>
                <Evidence ruleType={alert.ruleType} evidence={v.evidence} />
              </div>
            ))}
          </section>
          {alert.ruleType !== "CERTIFICATE_EXPIRING" && (
            <section className={`${cardClass} flex flex-col gap-3 p-5`} aria-labelledby="batches">
              <h2 id="batches" className="font-medium">
                Affected batches
              </h2>
              <AffectedBatches alert={alert} />
            </section>
          )}
        </div>
        <div className="flex flex-col gap-6">
          <AlertActions
            alert={alert}
            reload={async () => ({ isError: (await refetch()).isError })}
          />
          <ActionHistory subjectType="ALERT" subjectId={alert.id}>
            <HistoryRow label="Alert raised" who="System" at={alert.raisedAt} />
          </ActionHistory>
        </div>
      </div>
    </div>
  );
}
