import { useState } from "react";
import type { components } from "@/api/provenance";
import { REASON_MAX, reasonError } from "@/features/suppliers/model";
import { inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { materialLabel } from "@/ui/format";
import { useLedgerWrite } from "./useLedgerWrite";
import { WriteFooter } from "./WriteFooter";
import { WriteProblem } from "./WriteProblem";

type Asset = components["schemas"]["AssetSummary"];
type CancelRequest = components["schemas"]["CancelShipmentRequest"];

export function CancelShipmentDialog({ asset, onClose }: { asset: Asset; onClose: () => void }) {
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string>();
  const write = useLedgerWrite<CancelRequest>(
    "/api/provenance/assets/{id}/shipments/cancel",
    () => ({ reason: reason.trim() }),
    asset.id,
  );

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const next = reasonError(reason);
    setError(next);
    if (!next) write.submit().then(onClose, () => {});
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={`Cancel shipment of ${materialLabel(asset.material)}`}
      description="The batch comes back to you. The reason is kept in the ledger."
    >
      <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
        <Field label="Reason" error={error}>
          {(p) => (
            <textarea
              {...p}
              rows={3}
              maxLength={REASON_MAX}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              className={`${inputClass} h-auto py-2`}
            />
          )}
        </Field>
        {write.problem && <WriteProblem problem={write.problem} />}
        <WriteFooter
          requestId={write.requestId}
          pending={write.pending}
          submitLabel="Cancel shipment"
          onCancel={onClose}
        />
      </form>
    </Dialog>
  );
}
