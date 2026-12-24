import { createFileRoute } from "@tanstack/react-router";
import { useCallback } from "react";
import { AlertsPage } from "@/features/alerts/AlertsPage";
import { SEVERITIES, STATUSES, type AlertFilters } from "@/features/alerts/queries";

const oneOf = <T extends string>(options: readonly T[], v: unknown) => options.find((o) => o === v);

export const Route = createFileRoute("/_app/alerts/")({
  validateSearch: (s: Record<string, unknown>): Omit<AlertFilters, "page"> & { page?: number } => {
    const page = Number(s.page);
    const status = oneOf([...STATUSES, "ALL"] as const, s.status);
    return {
      status: status === "OPEN" ? undefined : status,
      severity: oneOf(SEVERITIES, s.severity),
      supplierId: typeof s.supplierId === "string" && s.supplierId ? s.supplierId : undefined,
      page: Number.isInteger(page) && page > 0 ? page : undefined,
    };
  },
  component: function AlertsRoute() {
    const search = Route.useSearch();
    const navigate = Route.useNavigate();
    const onChange = useCallback(
      (patch: Partial<AlertFilters>) =>
        void navigate({
          search: (prev) => {
            const next = { ...prev, ...patch };
            return {
              ...next,
              status: next.status === "OPEN" ? undefined : next.status,
              page: next.page || undefined,
            };
          },
        }),
      [navigate],
    );
    return <AlertsPage filters={{ ...search, page: search.page ?? 0 }} onChange={onChange} />;
  },
});
