import { Check } from "lucide-react";
import type { components } from "@/api/provenance";
import { cn } from "@/lib/utils";
import { AssetId } from "@/ui/AssetId";
import { Quantity } from "@/ui/Quantity";
import { StatusBadge } from "@/ui/StatusBadge";
import { materialLabel, shortId } from "@/ui/format";

type Asset = components["schemas"]["AssetSummary"];

type Props = {
  assets: Asset[];
  selected: string[];
  onToggle: (id: string) => void;
  error?: string;
};

/** Only ACTIVE assets can be used; in transit and consumed ones stay visible but disabled. */
export function TransformInputs({ assets, selected, onToggle, error }: Props) {
  const usable = assets.filter((a) => a.status === "ACTIVE").length;
  return (
    <section aria-labelledby="in-h" className="flex flex-col gap-3">
      <div className="flex items-baseline justify-between">
        <h2 id="in-h" className="text-md leading-6 font-medium">
          Inputs
        </h2>
        <span className="text-sm text-text-muted">
          {selected.length} of {usable} usable batches selected
        </span>
      </div>
      <div className="flex flex-col gap-2">
        {assets.map((a) => {
          const usableRow = a.status === "ACTIVE";
          const on = selected.includes(a.id);
          return (
            <div
              key={a.id}
              data-pick
              className={cn(
                "flex min-h-12 items-center gap-3 rounded-inner border border-hairline px-3 py-2",
                on && "border-accent bg-accent/5",
                !usableRow && "text-text-muted",
              )}
            >
              <label className="relative grid size-5 shrink-0 place-items-center">
                <input
                  type="checkbox"
                  checked={on}
                  disabled={!usableRow}
                  onChange={() => onToggle(a.id)}
                  aria-label={`${materialLabel(a.material)} ${shortId(a.id)}`}
                  className="peer absolute inset-0 m-0 cursor-pointer opacity-0 disabled:cursor-not-allowed"
                />
                <span className="grid size-5 place-items-center rounded-[6px] border border-hairline-strong peer-checked:border-accent peer-checked:bg-accent peer-focus-visible:ring-2 peer-focus-visible:ring-focus/40 peer-disabled:opacity-50">
                  {on && (
                    <Check className="size-4 text-on-accent" strokeWidth={1.5} aria-hidden="true" />
                  )}
                </span>
              </label>
              <span className="flex min-w-0 flex-1 flex-wrap items-center gap-x-2 gap-y-1">
                <span className={usableRow ? "text-text" : undefined}>
                  {materialLabel(a.material)}
                </span>
                <AssetId id={a.id} />
                {!usableRow && <StatusBadge status={a.status} />}
              </span>
              <Quantity value={a.quantity} unit={a.unit} />
            </div>
          );
        })}
        {assets.length === 0 && <p className="text-text-2">You do not hold any batches yet.</p>}
      </div>
      {error && <p className="text-sm text-negative">{error}</p>}
    </section>
  );
}
