import { Link } from "@tanstack/react-router";
import { CircleCheck } from "lucide-react";
import type { components } from "@/api/provenance";
import { AssetId } from "@/ui/AssetId";
import { Quantity } from "@/ui/Quantity";
import { button, cardClass } from "@/ui/controls";
import { materialLabel } from "@/ui/format";

type Result = components["schemas"]["LedgerWriteResult"];

type Props = { title: string; result: Result; againLabel: string; onAgain: () => void };

export function Recorded({ title, result, againLabel, onAgain }: Props) {
  const assets = result.assets.filter((a) => a.role !== "INPUT");
  return (
    <section className={`${cardClass} flex max-w-xl flex-col gap-4 p-5`} aria-live="polite">
      <div className="flex items-center gap-2 text-md font-medium text-positive">
        <CircleCheck className="size-5" strokeWidth={1.5} aria-hidden="true" />
        <h2>{title}</h2>
      </div>
      {result.replayed && (
        <p className="text-sm text-text-muted">
          This was already recorded, so nothing new was added.
        </p>
      )}
      <ul className="flex flex-col gap-2">
        {assets.map((a) => (
          <li key={a.id} className="flex items-center justify-between gap-3">
            <span className="flex items-center gap-2">
              <span>{materialLabel(a.material)}</span>
              <AssetId id={a.id} />
            </span>
            <Quantity value={a.quantity} unit={a.unit} />
          </li>
        ))}
      </ul>
      <div className="flex gap-2">
        {assets[0] && (
          <Link to="/assets/$assetId" params={{ assetId: assets[0].id }} className={button.primary}>
            Open asset
          </Link>
        )}
        <button type="button" className={button.secondary} onClick={onAgain}>
          {againLabel}
        </button>
      </div>
    </section>
  );
}
