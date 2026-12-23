import { createFileRoute } from "@tanstack/react-router";
import { useCallback } from "react";
import { AuditsPage } from "@/features/audits/AuditsPage";
import { STATUSES, type AuditFilters } from "@/features/audits/queries";

export const Route = createFileRoute("/_app/audits/")({
  validateSearch: (s: Record<string, unknown>): Omit<AuditFilters, "page"> & { page?: number } => {
    const page = Number(s.page);
    return {
      status: STATUSES.find((o) => o === s.status),
      supplierId: typeof s.supplierId === "string" && s.supplierId ? s.supplierId : undefined,
      page: Number.isInteger(page) && page > 0 ? page : undefined,
    };
  },
  component: function AuditsRoute() {
    const search = Route.useSearch();
    const navigate = Route.useNavigate();
    const onChange = useCallback(
      (patch: Partial<AuditFilters>) =>
        void navigate({
          search: (prev) => {
            const next = { ...prev, ...patch };
            return { ...next, page: next.page || undefined };
          },
        }),
      [navigate],
    );
    return <AuditsPage filters={{ ...search, page: search.page ?? 0 }} onChange={onChange} />;
  },
});
