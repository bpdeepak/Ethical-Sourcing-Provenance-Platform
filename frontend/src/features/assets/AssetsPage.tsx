import { Search, X } from "lucide-react";
import { useEffect, useState } from "react";
import { useDirectory } from "@/features/directory/useDirectory";
import { button, cardClass } from "@/ui/controls";
import { FilterTabs } from "@/ui/FilterTabs";
import { ListPager } from "@/ui/ListPager";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { AssetTable } from "./AssetTable";
import { ASSET_PAGE_SIZE, useAssets, type AssetFilters } from "./queries";

const STATUSES = ["ACTIVE", "IN_TRANSIT", "CONSUMED"] as const;

type Props = { filters: AssetFilters; onChange: (patch: Partial<AssetFilters>) => void };

/** Officer view of every asset; the supplier filters arrive from other pages. */
export function AssetsPage({ filters, onChange }: Props) {
  const { status, material, holder, madeBy, page } = filters;
  const { data, error, refetch } = useAssets(filters);
  const { supplierName } = useDirectory([holder, madeBy].filter((id) => id !== undefined));
  const [draft, setDraft] = useState(material ?? "");

  useEffect(() => {
    const next = draft.trim().toUpperCase() || undefined;
    if (next === material) return;
    const t = window.setTimeout(() => onChange({ material: next, page: 0 }), 250);
    return () => window.clearTimeout(t);
  }, [draft, material, onChange]);

  const rows = data?.content ?? [];
  const total = data?.total ?? 0;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Assets</h1>
        <p className="mt-1 text-text-2">Every batch on the ledger, wherever it is held.</p>
      </div>
      <section className={cardClass}>
        <div className="flex flex-wrap items-center justify-between gap-4 px-5 py-4">
          <FilterTabs
            label="Status"
            options={STATUSES}
            labels={{ ACTIVE: "Held" }}
            value={status}
            onChange={(next) => onChange({ status: next, page: 0 })}
          />
          <div className="flex items-center gap-3">
            {holder && (
              <SupplierChip
                prefix="Held by"
                name={supplierName(holder) ?? holder}
                clearLabel="Clear holder filter"
                onClear={() => onChange({ holder: undefined, page: 0 })}
              />
            )}
            {madeBy && (
              <SupplierChip
                prefix="Made by"
                name={supplierName(madeBy) ?? madeBy}
                clearLabel="Clear maker filter"
                onClear={() => onChange({ madeBy: undefined, page: 0 })}
              />
            )}
            <label className="flex h-9 w-64 items-center gap-2 rounded-control border border-hairline-strong bg-surface px-3 text-text-muted focus-within:border-focus focus-within:ring-2 focus-within:ring-focus/25">
              <Search className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
              <span className="sr-only">Filter by material</span>
              <input
                type="search"
                placeholder="Material"
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                className="min-w-0 flex-1 bg-transparent text-text outline-none"
              />
            </label>
          </div>
        </div>
        {error && (
          <div className="px-5 pb-4">
            <ProblemNotice problem={error} onRetry={() => void refetch()} />
          </div>
        )}
        <AssetTable assets={rows} />
        {data && rows.length === 0 && (
          <p className="px-5 py-6 text-text-2">No assets match these filters.</p>
        )}
        <ListPager
          page={page}
          size={ASSET_PAGE_SIZE}
          total={total}
          onPage={(next) => onChange({ page: next })}
        />
      </section>
    </div>
  );
}

type ChipProps = { prefix: string; name: string; clearLabel: string; onClear: () => void };

function SupplierChip({ prefix, name, clearLabel, onClear }: ChipProps) {
  return (
    <button type="button" className={button.small} onClick={onClear}>
      {prefix} {name}
      <X className="size-4" strokeWidth={1.5} aria-hidden="true" />
      <span className="sr-only">{clearLabel}</span>
    </button>
  );
}
