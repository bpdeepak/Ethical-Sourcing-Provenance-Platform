import { Link } from "@tanstack/react-router";
import { DirectoryNotice } from "@/features/directory/DirectoryNotice";
import { useDirectory } from "@/features/directory/useDirectory";
import { cn } from "@/lib/utils";
import { cardClass, inputClass } from "@/ui/controls";
import { FilterTabs } from "@/ui/FilterTabs";
import { formatWhen } from "@/ui/format";
import { ListPager } from "@/ui/ListPager";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { SeverityBadge } from "@/ui/SeverityBadge";
import { StatusBadge } from "@/ui/StatusBadge";
import { ALERT_PAGE_SIZE, SEVERITIES, STATUSES, useAlerts, type AlertFilters } from "./queries";

type Props = { filters: AlertFilters; onChange: (patch: Partial<AlertFilters>) => void };

export function AlertsPage({ filters, onChange }: Props) {
  const { status = "OPEN", severity, supplierId, page } = filters;
  const { data, error, refetch } = useAlerts(filters);
  const { entries, failed } = useDirectory();
  const rows = data?.content ?? [];
  const unlisted = supplierId && !entries.some((s) => s.id === supplierId);

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Alerts</h1>
        <p className="mt-1 text-text-2">What the compliance rules flagged.</p>
      </div>
      <section className={cardClass}>
        <div className="flex flex-wrap items-center gap-4 px-5 py-4">
          <FilterTabs
            label="Status"
            options={STATUSES}
            value={status === "ALL" ? undefined : status}
            onChange={(next) => onChange({ status: next ?? "ALL", page: 0 })}
          />
          <FilterTabs
            label="Severity"
            options={SEVERITIES}
            value={severity}
            onChange={(next) => onChange({ severity: next, page: 0 })}
          />
          <select
            aria-label="Supplier"
            value={supplierId ?? ""}
            onChange={(e) => onChange({ supplierId: e.target.value || undefined, page: 0 })}
            className={cn(inputClass, "ml-auto w-64")}
          >
            <option value="">All suppliers</option>
            {unlisted && <option value={supplierId}>{supplierId}</option>}
            {entries.map((s) => (
              <option key={s.id} value={s.id}>
                {s.name}
              </option>
            ))}
          </select>
        </div>
        <DirectoryNotice failed={failed} />
        {error && (
          <div className="px-5 pb-4">
            <ProblemNotice problem={error} onRetry={() => void refetch()} />
          </div>
        )}
        <table className="w-full border-collapse">
          <thead>
            <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
              {["Alert", "Severity", "Status", "Supplier", "Raised"].map((head) => (
                <th key={head} scope="col" className="h-10 px-4 font-medium first:px-5 last:px-5">
                  {head}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((a) => (
              <tr
                key={a.id}
                className="border-b border-hairline last:border-0 hover:bg-text/[0.04]"
              >
                <td className="h-13 px-5 py-2">
                  <Link
                    to="/alerts/$alertId"
                    params={{ alertId: a.id }}
                    className="font-medium hover:text-accent-ink"
                  >
                    {a.title}
                  </Link>
                </td>
                <td className="px-4">
                  <SeverityBadge severity={a.severity} />
                </td>
                <td className="px-4">
                  <StatusBadge status={a.status} />
                </td>
                <td className="px-4 text-text-2">{a.supplierName ?? a.supplierId}</td>
                <td className="px-5 text-text-2">{formatWhen(a.raisedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {data?.page.totalElements === 0 && (
          <p className="px-5 py-6 text-text-2">No alerts match these filters.</p>
        )}
        <ListPager
          page={page}
          size={ALERT_PAGE_SIZE}
          total={data?.page.totalElements}
          onPage={(next) => onChange({ page: next })}
        />
      </section>
    </div>
  );
}
