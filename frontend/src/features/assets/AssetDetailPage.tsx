import { ApiProblem } from "@/api/problem";
import { useSession } from "@/auth/useSession";
import { useDirectory } from "@/features/directory/useDirectory";
import { ChainCheck } from "@/features/ledger/ChainCheck";
import { AssetId } from "@/ui/AssetId";
import { NotVisible } from "@/ui/NotVisible";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { Quantity } from "@/ui/Quantity";
import { StatusBadge } from "@/ui/StatusBadge";
import { materialLabel } from "@/ui/format";
import { AssetActions } from "./AssetActions";
import { EventsPanel } from "./EventsPanel";
import { useAsset } from "./queries";
import { TracePanel } from "./TracePanel";

export function AssetDetailPage({ assetId }: { assetId: string }) {
  const { user } = useSession();
  const { data, error, refetch } = useAsset(assetId);
  const { supplierName } = useDirectory(
    data?.asset.holderSupplierId ? [data.asset.holderSupplierId] : [],
  );

  if (error instanceof ApiProblem && error.status === 404) {
    return (
      <div className="max-w-md space-y-2">
        <h1 className="text-xl font-medium">Asset not found</h1>
        <p className="text-text-2">It does not exist, or you cannot see it.</p>
      </div>
    );
  }
  const notice = error && <ProblemNotice problem={error} onRetry={() => void refetch()} />;
  if (!data) return notice || <p className="text-text-2">Loading asset</p>;

  const { asset, events } = data;
  const holder = asset.holderSupplierId;
  return (
    <div className="flex flex-col gap-6">
      {notice}
      <div className="flex flex-wrap items-start justify-between gap-6">
        <div>
          <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">
            {materialLabel(asset.material)}
          </h1>
          <div className="flex items-center gap-2 text-sm text-text-muted">
            <span>Asset</span>
            <AssetId id={asset.id} />
          </div>
        </div>
        <dl className="flex flex-wrap items-start gap-x-8 gap-y-2">
          <Fact label="Quantity">
            <Quantity value={asset.quantity} unit={asset.unit} />
          </Fact>
          <Fact label="Held by">
            {holder ? (
              (supplierName(holder) ?? <code className="font-mono text-sm">{holder}</code>)
            ) : (
              <NotVisible />
            )}
          </Fact>
          <Fact label="Status">
            <StatusBadge status={asset.status} />
          </Fact>
        </dl>
      </div>
      <AssetActions asset={asset} supplierId={user.supplierId} />
      <ChainCheck assetId={asset.id} events={events} />
      <TracePanel assetId={asset.id} canForward={user.roles.includes("officer")} />
      <EventsPanel events={events} />
    </div>
  );
}

function Fact({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-1">
      <dt className="text-xs leading-4 text-text-muted">{label}</dt>
      <dd>{children}</dd>
    </div>
  );
}
