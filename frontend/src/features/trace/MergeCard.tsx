import { ArrowRight } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/utils";
import { AssetId } from "@/ui/AssetId";
import { Quantity } from "@/ui/Quantity";
import { StatusBadge } from "@/ui/StatusBadge";
import { formatQuantity, materialLabel } from "@/ui/format";

/** Structural subset of a trace node, so previews of not-yet-created outputs can use the card too. */
export type MergeItem = {
  id?: string;
  material: string;
  quantity: number;
  unit: string;
  status?: string;
  note?: string;
};

type Props = {
  inputs: MergeItem[];
  outputs: MergeItem[];
  siteLabel: ReactNode;
  supplierLabel?: ReactNode;
  whenLabel?: string;
  /** Shown in the In column when the inputs are listed in another step. */
  inputsNote?: ReactNode;
  notes?: ReactNode[];
};

function totalsPerUnit(items: MergeItem[], direction: "in" | "out") {
  const sums = new Map<string, number>();
  for (const item of items) sums.set(item.unit, (sums.get(item.unit) ?? 0) + item.quantity);
  return [...sums].map(([unit, sum]) => `${formatQuantity(sum, unit)} ${direction}`);
}

function Item({ item }: { item: MergeItem }) {
  return (
    <div className="flex min-h-8 min-w-0 flex-wrap items-center justify-between gap-x-3 gap-y-1">
      <span className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1">
        <span className="text-text">{materialLabel(item.material)}</span>
        {item.id && <AssetId id={item.id} />}
        {item.note && <span className="text-xs text-text-muted">{item.note}</span>}
        {item.status && <StatusBadge status={item.status} />}
      </span>
      <Quantity value={item.quantity} unit={item.unit} className="max-w-full" />
    </div>
  );
}

function Column({ label, items, note }: { label: string; items: MergeItem[]; note?: ReactNode }) {
  return (
    <div className="flex min-w-0 flex-col gap-2">
      <div className="text-xs leading-4 text-text-muted">{label}</div>
      {items.map((item, i) => (
        <Item key={item.id ?? i} item={item} />
      ))}
      {items.length === 0 && note && <div className="text-sm text-text-muted">{note}</div>}
    </div>
  );
}

function Totals({ lines }: { lines: string[] }) {
  return lines.map((line, i) => (
    <span key={line}>
      {i > 0 && ", "}
      <strong className="font-medium text-text">{line}</strong>
    </span>
  ));
}

export function MergeCard({
  inputs,
  outputs,
  siteLabel,
  supplierLabel,
  whenLabel,
  inputsNote,
  notes = [],
}: Props) {
  const created = inputs.length === 0 && !inputsNote;
  return (
    <article className="min-w-0 rounded-card border border-hairline bg-surface-raised p-2 shadow-card">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 px-3 pt-2 pb-3">
        <div className="min-w-0">
          <div className="text-md leading-6 font-medium [overflow-wrap:anywhere]">{siteLabel}</div>
          {supplierLabel && (
            <div className="text-sm text-text-muted [overflow-wrap:anywhere]">{supplierLabel}</div>
          )}
        </div>
        {whenLabel && <div className="text-sm whitespace-nowrap text-text-muted">{whenLabel}</div>}
      </div>
      <div
        data-part="body"
        className={cn(
          "grid items-center gap-2 rounded-inner bg-bg-sunken p-4",
          created ? "grid-cols-[minmax(0,1fr)]" : "grid-cols-[minmax(0,1fr)_32px_minmax(0,1fr)]",
        )}
      >
        {created ? (
          <Column label="Created here" items={outputs} />
        ) : (
          <>
            <Column label="In" items={inputs} note={inputsNote} />
            <div className="grid place-items-center text-text-muted">
              <ArrowRight className="size-4" strokeWidth={1.5} aria-hidden="true" />
            </div>
            <Column label="Out" items={outputs} />
          </>
        )}
      </div>
      {!created && inputs.length > 0 && (
        <p className="px-3 pt-3 pb-2 text-sm leading-5 text-text-2">
          <Totals lines={totalsPerUnit(inputs, "in")} /> {"→"}{" "}
          <Totals lines={totalsPerUnit(outputs, "out")} />
        </p>
      )}
      {notes.length > 0 && (
        <div className="flex flex-col gap-1 px-3 pt-1 pb-2 text-sm text-text-muted">
          {notes.map((n, i) => (
            <div key={i}>{n}</div>
          ))}
        </div>
      )}
    </article>
  );
}
