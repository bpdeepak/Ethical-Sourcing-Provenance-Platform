import { createFileRoute } from "@tanstack/react-router";
import { useCallback } from "react";
import { requireRole } from "@/auth/guards";
import { AssetsPage } from "@/features/assets/AssetsPage";
import type { AssetFilters } from "@/features/assets/queries";

const text = (v: unknown) => (typeof v === "string" && v !== "" ? v : undefined);

export const Route = createFileRoute("/_app/assets/")({
  staticData: { crumb: "Assets" },
  beforeLoad: requireRole("officer"),
  validateSearch: (
    s: Record<string, unknown>,
  ): Omit<AssetFilters, "page" | "size"> & { page?: number } => {
    const page = Number(s.page);
    return {
      status: text(s.status),
      material: text(s.material),
      holder: text(s.holder),
      madeBy: text(s.madeBy),
      page: Number.isInteger(page) && page > 0 ? page : undefined,
    };
  },
  component: function AssetsRoute() {
    const search = Route.useSearch();
    const filters = { ...search, page: search.page ?? 0 };
    const navigate = Route.useNavigate();
    const onChange = useCallback(
      (patch: Partial<AssetFilters>) =>
        void navigate({
          search: (prev) => ({
            ...prev,
            ...patch,
            page: ("page" in patch ? patch.page : prev.page) || undefined,
          }),
        }),
      [navigate],
    );
    return <AssetsPage filters={filters} onChange={onChange} />;
  },
});
