import { useState } from "react";
import type { components } from "@/api/provenance";
import { Dialog } from "@/ui/Dialog";
import { materialLabel } from "@/ui/format";
import { SitePicker } from "./SitePicker";
import { useLedgerWrite } from "./useLedgerWrite";
import { useMySites } from "./useMySites";
import { WriteFooter } from "./WriteFooter";
import { WriteProblem } from "./WriteProblem";

type Asset = components["schemas"]["AssetSummary"];
type ReceiveRequest = components["schemas"]["ReceiveRequest"];

export function ReceiveDialog({ asset, onClose }: { asset: Asset; onClose: () => void }) {
  const sites = useMySites();
  const [siteId, setSiteId] = useState("");
  const [error, setError] = useState<string>();
  const write = useLedgerWrite<ReceiveRequest>(
    "/api/provenance/assets/{id}/receipt",
    () => ({ siteId }),
    asset.id,
  );

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const next = siteId ? undefined : "Choose the site it arrived at";
    setError(next);
    if (!next) write.submit().then(onClose, () => {});
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={`Receive ${materialLabel(asset.material)}`}
      description="Confirm the batch arrived and where you are keeping it."
    >
      <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
        <SitePicker sites={sites} value={siteId} onChange={setSiteId} error={error} />
        {write.problem && <WriteProblem problem={write.problem} />}
        <WriteFooter
          requestId={write.requestId}
          pending={write.pending}
          submitLabel="Receive"
          onCancel={onClose}
        />
      </form>
    </Dialog>
  );
}
