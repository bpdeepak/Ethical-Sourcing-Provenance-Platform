import { useState } from "react";
import type { components } from "@/api/provenance";
import { CancelShipmentDialog } from "@/features/record/CancelShipmentDialog";
import { ReceiveDialog } from "@/features/record/ReceiveDialog";
import { ShipDialog } from "@/features/record/ShipDialog";
import { button } from "@/ui/controls";

type Asset = components["schemas"]["AssetSummary"];
type Dialog = "ship" | "receive" | "cancel";

/** Buttons follow what the API allows: the holder ships or cancels, the consignee receives. */
export function AssetActions({ asset, supplierId }: { asset: Asset; supplierId: string | null }) {
  const [open, setOpen] = useState<Dialog>();
  if (!supplierId) return null;
  const holds = asset.holderSupplierId === supplierId;
  const inTransit = asset.status === "IN_TRANSIT";
  const close = () => setOpen(undefined);
  return (
    <div className="flex gap-2">
      {holds && asset.status === "ACTIVE" && (
        <button type="button" className={button.primary} onClick={() => setOpen("ship")}>
          Ship
        </button>
      )}
      {holds && inTransit && (
        <button type="button" className={button.danger} onClick={() => setOpen("cancel")}>
          Cancel shipment
        </button>
      )}
      {asset.consignedTo === supplierId && inTransit && (
        <button type="button" className={button.primary} onClick={() => setOpen("receive")}>
          Receive
        </button>
      )}
      {open === "ship" && <ShipDialog asset={asset} onClose={close} />}
      {open === "receive" && <ReceiveDialog asset={asset} onClose={close} />}
      {open === "cancel" && <CancelShipmentDialog asset={asset} onClose={close} />}
    </div>
  );
}
