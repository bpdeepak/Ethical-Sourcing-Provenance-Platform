import { createFileRoute } from "@tanstack/react-router";
import { SupplierDetailPage } from "@/features/suppliers/SupplierDetailPage";

export const Route = createFileRoute("/_app/suppliers/$supplierId")({
  staticData: { crumb: "Supplier" },
  component: function SupplierRoute() {
    const { supplierId } = Route.useParams();
    return <SupplierDetailPage supplierId={supplierId} />;
  },
});
