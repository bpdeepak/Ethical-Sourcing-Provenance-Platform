import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { AssetDetailPage } from "@/features/assets/AssetDetailPage";

export const Route = createFileRoute("/_app/assets/$assetId")({
  staticData: { crumb: "Asset" },
  beforeLoad: requireRole("officer", "supplier"),
  component: function AssetRoute() {
    const { assetId } = Route.useParams();
    return <AssetDetailPage assetId={assetId} />;
  },
});
