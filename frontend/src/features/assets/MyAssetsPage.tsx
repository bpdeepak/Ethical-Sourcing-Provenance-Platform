import { Link } from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useState } from "react";
import { useSession } from "@/auth/useSession";
import { cn } from "@/lib/utils";
import { button, cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { AssetTable } from "./AssetTable";
import { useAssets } from "./queries";
import { LIST_LIMIT, TruncatedNotice } from "./TruncatedNotice";

type Tab = "held" | "incoming";

/** The API returns held and consigned assets together; the tabs split them. */
export function MyAssetsPage() {
  const { user } = useSession();
  const { data, error, refetch } = useAssets({ page: 0, size: LIST_LIMIT });
  const [tab, setTab] = useState<Tab>("held");
  const all = data?.content ?? [];
  // Consumed assets keep their holder but are no longer held stock.
  const held = all.filter((a) => a.holderSupplierId === user.supplierId && a.status !== "CONSUMED");
  const incoming = all.filter(
    (a) =>
      a.consignedTo === user.supplierId &&
      a.status === "IN_TRANSIT" &&
      a.holderSupplierId !== user.supplierId,
  );
  const rows = tab === "held" ? held : incoming;

  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-start justify-between gap-6">
        <div>
          <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">My assets</h1>
          <p className="mt-1 text-text-2">What you hold, and what is on its way to you.</p>
        </div>
        <div className="flex gap-2">
          <Link to="/my/harvest" className={button.secondary}>
            <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
            Record harvest
          </Link>
          <Link to="/my/transform" className={button.primary}>
            <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
            Record transformation
          </Link>
        </div>
      </div>
      <section className={cardClass}>
        <div
          role="tablist"
          aria-label="Assets"
          className="flex gap-1 border-b border-hairline px-3"
        >
          {(
            [
              ["held", "Held", held.length],
              ["incoming", "Incoming", incoming.length],
            ] as const
          ).map(([id, label, count]) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={tab === id}
              onClick={() => setTab(id)}
              className={cn(
                "-mb-px h-11 border-b-2 border-transparent px-3 text-text-2 hover:text-text",
                tab === id && "border-accent text-text",
              )}
            >
              {label} <span className="font-mono text-sm text-text-muted">{count}</span>
            </button>
          ))}
        </div>
        {error && (
          <div className="p-5">
            <ProblemNotice problem={error} onRetry={() => void refetch()} />
          </div>
        )}
        <TruncatedNotice shown={all.length} total={data?.total ?? 0} />
        <AssetTable assets={rows} />
        {data && rows.length === 0 && (
          <p className="px-5 py-6 text-text-2">
            {tab === "held" ? "You do not hold any batches yet." : "Nothing is on its way to you."}
          </p>
        )}
      </section>
    </div>
  );
}
