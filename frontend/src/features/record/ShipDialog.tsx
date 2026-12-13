import { useState } from "react";
import type { components } from "@/api/provenance";
import { useDirectory } from "@/features/directory/useDirectory";
import { useSession } from "@/auth/useSession";
import { inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { materialLabel } from "@/ui/format";
import { SitePicker } from "./SitePicker";
import { useLedgerWrite } from "./useLedgerWrite";
import { useMySites } from "./useMySites";
import { WriteFooter } from "./WriteFooter";
import { WriteProblem } from "./WriteProblem";

type Asset = components["schemas"]["AssetSummary"];
type ShipRequest = components["schemas"]["ShipRequest"];

export function ShipDialog({ asset, onClose }: { asset: Asset; onClose: () => void }) {
  const { user } = useSession();
  const sites = useMySites();
  const { entries } = useDirectory();
  const [to, setTo] = useState("");
  const [siteId, setSiteId] = useState("");
  const [errors, setErrors] = useState<{ to?: string; site?: string }>({});
  const write = useLedgerWrite<ShipRequest>(
    "/api/provenance/assets/{id}/shipments",
    () => ({ to, siteId }),
    asset.id,
  );
  // Self is dropped here so a shipment to yourself cannot even be chosen.
  const consignees = entries.filter((e) => e.id !== user.supplierId);

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const next = {
      to: to ? undefined : "Choose who receives it",
      site: siteId ? undefined : "Choose the site it ships from",
    };
    setErrors(next);
    if (next.to || next.site) return;
    write.submit().then(onClose, () => {});
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={`Ship ${materialLabel(asset.material)}`}
      description="The receiving supplier confirms it when it arrives."
    >
      <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
        <Field label="Ship to" error={errors.to}>
          {(p) => (
            <select
              {...p}
              className={inputClass}
              value={to}
              onChange={(e) => setTo(e.target.value)}
            >
              <option value="">Choose a supplier</option>
              {consignees.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          )}
        </Field>
        <SitePicker sites={sites} value={siteId} onChange={setSiteId} error={errors.site} />
        {write.problem && <WriteProblem problem={write.problem} />}
        <WriteFooter
          requestId={write.requestId}
          pending={write.pending}
          submitLabel="Ship"
          onCancel={onClose}
        />
      </form>
    </Dialog>
  );
}
