import { Plus } from "lucide-react";
import { useState } from "react";
import { CertificatesPanel } from "@/features/suppliers/CertificatesPanel";
import { useMe } from "@/features/suppliers/queries";
import { button } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { SubmitCertificateDialog } from "./SubmitCertificateDialog";

export function MyCertificatesPage() {
  const me = useMe();
  const [submitting, setSubmitting] = useState(false);
  const supplierId = me.data?.supplierId ?? undefined;

  const notice = me.error && <ProblemNotice problem={me.error} onRetry={() => void me.refetch()} />;
  if (me.data && !supplierId)
    return <p className="text-text-2">Your account is not linked to a supplier.</p>;
  if (!supplierId) return notice || <p className="text-text-2">Loading certificates</p>;

  return (
    <div className="flex flex-col gap-6">
      {notice}
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">My certificates</h1>
        <p className="mt-1 text-text-2">
          An officer verifies each certificate before it counts towards your eligibility.
        </p>
      </div>
      <CertificatesPanel
        supplierId={supplierId}
        canReview={false}
        headerAction={
          <button type="button" className={button.primary} onClick={() => setSubmitting(true)}>
            <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
            Submit certificate
          </button>
        }
      />
      {submitting && (
        <SubmitCertificateDialog supplierId={supplierId} onClose={() => setSubmitting(false)} />
      )}
    </div>
  );
}
