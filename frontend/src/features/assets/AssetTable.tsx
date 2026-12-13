import { Link } from "@tanstack/react-router";
import type { components } from "@/api/provenance";
import { DirectoryNotice } from "@/features/directory/DirectoryNotice";
import { useDirectory } from "@/features/directory/useDirectory";
import { AssetId } from "@/ui/AssetId";
import { NotVisible } from "@/ui/NotVisible";
import { Quantity } from "@/ui/Quantity";
import { StatusBadge } from "@/ui/StatusBadge";
import { formatDay, materialLabel } from "@/ui/format";

type Asset = components["schemas"]["AssetSummary"];

export function AssetTable({ assets }: { assets: Asset[] }) {
  const { supplierName, failed } = useDirectory(
    assets.flatMap((a) => (a.holderSupplierId ? [a.holderSupplierId] : [])),
  );
  return (
    <>
      <DirectoryNotice failed={failed} />
      <table className="w-full border-collapse">
        <thead>
          <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
            <th scope="col" className="h-10 px-5 font-medium">
              Asset
            </th>
            <th scope="col" className="h-10 px-4 text-right font-medium">
              Quantity
            </th>
            <th scope="col" className="h-10 px-4 font-medium">
              Held by
            </th>
            <th scope="col" className="h-10 px-4 font-medium">
              Status
            </th>
            <th scope="col" className="h-10 px-5 font-medium">
              Created
            </th>
          </tr>
        </thead>
        <tbody>
          {assets.map((a) => (
            <tr key={a.id} className="border-b border-hairline last:border-0 hover:bg-text/[0.04]">
              <td className="h-13 px-5 py-2">
                <div className="flex items-center gap-2">
                  <Link
                    to="/assets/$assetId"
                    params={{ assetId: a.id }}
                    className="font-medium hover:text-accent-ink"
                  >
                    {materialLabel(a.material)}
                  </Link>
                  <AssetId id={a.id} />
                </div>
              </td>
              <td className="px-4 text-right">
                <Quantity value={a.quantity} unit={a.unit} />
              </td>
              <td className="px-4 text-text-2">
                {a.holderSupplierId ? (
                  (supplierName(a.holderSupplierId) ?? (
                    <code className="font-mono text-sm">{a.holderSupplierId}</code>
                  ))
                ) : (
                  <NotVisible />
                )}
              </td>
              <td className="px-4">
                <StatusBadge status={a.status} />
              </td>
              <td className="px-5 text-text-2">{formatDay(a.createdAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </>
  );
}
