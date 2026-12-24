import { Link } from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useState } from "react";
import { useSession } from "@/auth/useSession";
import { DirectoryNotice } from "@/features/directory/DirectoryNotice";
import { useDirectory } from "@/features/directory/useDirectory";
import { cn } from "@/lib/utils";
import { button, cardClass, inputClass } from "@/ui/controls";
import { FilterTabs } from "@/ui/FilterTabs";
import { formatDate } from "@/ui/format";
import { ListPager } from "@/ui/ListPager";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { StatusBadge } from "@/ui/StatusBadge";
import { AUDIT_PAGE_SIZE, auditTitle, STATUSES, useAudits, type AuditFilters } from "./queries";
import { ScheduleAuditDialog } from "./ScheduleAuditDialog";

type Props = { filters: AuditFilters; onChange: (patch: Partial<AuditFilters>) => void };

export function AuditsPage({ filters, onChange }: Props) {
  const { status, supplierId, page } = filters;
  const { roles } = useSession().user;
  const officer = roles.includes("officer");
  const pickSupplier = officer || roles.includes("auditor");
  const { data, error, refetch } = useAudits(filters);
  const { entries, failed } = useDirectory();
  const [scheduling, setScheduling] = useState(false);
  const rows = data?.content ?? [];
  const unlisted = supplierId && !entries.some((s) => s.id === supplierId);

  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-end justify-between gap-4">
        <div>
          <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">
            {officer ? "Audits" : "My audits"}
          </h1>
          <p className="mt-1 text-text-2">Checks of suppliers against a standard.</p>
        </div>
        {officer && (
          <button type="button" className={button.primary} onClick={() => setScheduling(true)}>
            <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
            Schedule audit
          </button>
        )}
      </div>
      {scheduling && <ScheduleAuditDialog onClose={() => setScheduling(false)} />}
      <section className={cardClass}>
        <div className="flex flex-wrap items-center gap-4 px-5 py-4">
          <FilterTabs
            label="Status"
            options={STATUSES}
            value={status}
            onChange={(next) => onChange({ status: next, page: 0 })}
          />
          {pickSupplier && (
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
          )}
        </div>
        {pickSupplier && <DirectoryNotice failed={failed} />}
        {error && (
          <div className="px-5 pb-4">
            <ProblemNotice problem={error} onRetry={() => void refetch()} />
          </div>
        )}
        <table className="w-full border-collapse">
          <thead>
            <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
              {["Audit", "Status", "Outcome", "Due"].map((head) => (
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
                    to="/audits/$auditId"
                    params={{ auditId: a.id }}
                    className="font-medium hover:text-accent-ink"
                  >
                    {auditTitle(a)}
                  </Link>
                </td>
                <td className="px-4">
                  <StatusBadge status={a.status} />
                </td>
                <td className="px-4">{a.outcome && <StatusBadge status={a.outcome} />}</td>
                <td className="px-5 text-text-2">{formatDate(a.dueDate)}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {data?.page.totalElements === 0 && (
          <p className="px-5 py-6 text-text-2">No audits match these filters.</p>
        )}
        <ListPager
          page={page}
          size={AUDIT_PAGE_SIZE}
          total={data?.page.totalElements}
          onPage={(next) => onChange({ page: next })}
        />
      </section>
    </div>
  );
}
