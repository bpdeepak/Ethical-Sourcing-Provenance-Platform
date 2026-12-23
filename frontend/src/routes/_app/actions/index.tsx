import { createFileRoute } from "@tanstack/react-router";
import { useCallback } from "react";
import { requireRole } from "@/auth/guards";
import { ActionsPage } from "@/features/actions/ActionsPage";
import type { ActionFilters } from "@/features/actions/queries";

const text = (v: unknown) => (typeof v === "string" && v ? v : undefined);

export const Route = createFileRoute("/_app/actions/")({
  staticData: { crumb: "Action log" },
  beforeLoad: requireRole("officer"),
  validateSearch: (s: Record<string, unknown>): Omit<ActionFilters, "page"> & { page?: number } => {
    const page = Number(s.page);
    return {
      action: text(s.action),
      subjectType: text(s.subjectType),
      actorId: text(s.actorId),
      page: Number.isInteger(page) && page > 0 ? page : undefined,
    };
  },
  component: function ActionsRoute() {
    const search = Route.useSearch();
    const navigate = Route.useNavigate();
    const onChange = useCallback(
      (patch: Partial<ActionFilters>) =>
        void navigate({
          search: (prev) => {
            const next = { ...prev, ...patch };
            return { ...next, page: next.page || undefined };
          },
        }),
      [navigate],
    );
    return <ActionsPage filters={{ ...search, page: search.page ?? 0 }} onChange={onChange} />;
  },
});
