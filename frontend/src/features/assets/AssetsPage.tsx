import { Search, X } from "lucide-react";
import { useEffect, useState } from "react";
import { useDirectory } from "@/features/directory/useDirectory";
import { button, cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { AssetTable } from "./AssetTable";
import { ASSET_PAGE_SIZE, useAssets, type AssetFilters } from "./queries";

const STATUSES = [
  { value: undefined, label: "All" },
  { value: "ACTIVE", label: "Held" },
  { value: "IN_TRANSIT", label: "In transit" },
  { value: "CONSUMED", label: "Consumed" },
] as const;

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
  const first = page * ASSET_PAGE_SIZE + 1;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Assets</h1>
        <p className="mt-1 text-text-2">Every batch on the ledger, wherever it is held.</p>
      </div>
      <section className={cardClass}>
        <div className="flex flex-wrap items-center justify-between gap-4 px-5 py-4">
          <div
            role="group"
            aria-label="Status"
            className="inline-flex gap-0.5 rounded-control border border-hairline-strong p-0.5"
          >
            {STATUSES.map((s) => (
              <button
                key={s.label}
                type="button"
                aria-pressed={status === s.value}
                onClick={() => onChange({ status: s.value, page: 0 })}
                className="h-8 rounded-control px-3 text-sm text-text-2 transition-colors duration-(--dur-fast) ease-(--ease) hover:text-text aria-pressed:bg-bg-sunken aria-pressed:text-text aria-pressed:shadow-[inset_0_0_0_1px_var(--hairline)]"
              >
                {s.label}
              </button>
            ))}
          </div>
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
        <div className="flex items-center justify-between border-t border-hairline px-5 py-3 text-sm text-text-muted">
          <span>
            {total === 0 ? "0 results" : `${first} to ${first + rows.length - 1} of ${total}`}
          </span>
          <div className="flex gap-2">
            <button
              type="button"
              className={button.small}
              disabled={page === 0}
              onClick={() => onChange({ page: page - 1 })}
            >
              Previous
            </button>
            <button
              type="button"
              className={button.small}
              disabled={(page + 1) * ASSET_PAGE_SIZE >= total}
              onClick={() => onChange({ page: page + 1 })}
            >
              Next
            </button>
          </div>
        </div>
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
