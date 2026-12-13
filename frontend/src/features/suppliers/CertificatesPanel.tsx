import { useMutation } from "@tanstack/react-query";
import { useState, type ReactNode } from "react";
import { ApiProblem } from "@/api/problem";
import { supplierApi } from "@/api/client";
import type { CertificateResponse } from "./model";
import { button, cardClass } from "@/ui/controls";
import { formatDate, materialLabel } from "@/ui/format";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { StatusBadge } from "@/ui/StatusBadge";
import { standardLabel } from "./model";
import { useCertificates, useRefreshSupplier } from "./queries";
import { ReasonDialog } from "./ReasonDialog";

type Props = { supplierId: string; canReview: boolean; headerAction?: ReactNode };

export function CertificatesPanel({ supplierId, canReview, headerAction }: Props) {
  const { data, error, refetch } = useCertificates(supplierId);
  const refresh = useRefreshSupplier(supplierId);
  const [rejecting, setRejecting] = useState<string>();

  const review = useMutation({
    mutationFn: async ({ id, reason }: { id: string; reason?: string }) => {
      const path = { supplierId, certId: id };
      if (reason === undefined) {
        await supplierApi.POST("/api/suppliers/{supplierId}/certificates/{certId}/verify", {
          params: { path },
        });
      } else {
        await supplierApi.POST("/api/suppliers/{supplierId}/certificates/{certId}/reject", {
          params: { path },
          body: { reason },
        });
      }
    },
    onSuccess: () => setRejecting(undefined),
    onError: (e) => {
      if (e instanceof ApiProblem && e.status === 409) setRejecting(undefined);
    },
    onSettled: refresh,
  });

  const certs = data ?? [];
  return (
    <section className={cardClass} aria-labelledby="certs-h">
      <div className="flex items-center justify-between gap-4 px-5 py-4">
        <div className="flex items-baseline gap-4">
          <h2 id="certs-h" className="text-md leading-6 font-medium">
            Certificates
          </h2>
          {data && (
            <span className="text-sm text-text-muted">
              {certs.length} {certs.length === 1 ? "certificate" : "certificates"}
            </span>
          )}
        </div>
        {headerAction}
      </div>
      {(error || (review.error && !rejecting)) && (
        <div className="px-5 pb-4">
          <ProblemNotice
            problem={error ?? review.error}
            onRetry={error ? () => void refetch() : undefined}
          />
        </div>
      )}
      {data && certs.length === 0 && (
        <p className="px-5 pb-5 text-text-2">No certificates submitted yet.</p>
      )}
      {certs.length > 0 && (
        <table className="w-full border-collapse">
          <thead>
            <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
              {["Standard", "Issuer", "Materials", "Valid", "Status"].map((h) => (
                <th key={h} scope="col" className="h-10 px-4 font-medium">
                  {h}
                </th>
              ))}
              {canReview && (
                <th scope="col" className="h-10 px-4">
                  <span className="sr-only">Review</span>
                </th>
              )}
            </tr>
          </thead>
          <tbody>
            {certs.map((c) => (
              <CertificateRow
                key={c.id}
                cert={c}
                canReview={canReview}
                busy={review.isPending}
                onVerify={() => review.mutate({ id: c.id })}
                onReject={() => setRejecting(c.id)}
              />
            ))}
          </tbody>
        </table>
      )}
      {rejecting && (
        <ReasonDialog
          open
          title="Reject certificate"
          description="The supplier sees this reason next to the certificate."
          pending={review.isPending}
          problem={review.error}
          onSubmit={(reason) => review.mutate({ id: rejecting, reason })}
          onClose={() => {
            setRejecting(undefined);
            review.reset();
          }}
        />
      )}
    </section>
  );
}

function CertificateRow(props: {
  cert: CertificateResponse;
  canReview: boolean;
  busy: boolean;
  onVerify: () => void;
  onReject: () => void;
}) {
  const { cert: c, canReview, busy } = props;
  const reviewable = canReview && c.status === "PENDING_VERIFICATION";
  return (
    <tr className="border-b border-hairline last:border-0 hover:bg-text/[0.04]">
      <td className="px-4 py-3 align-top">
        <div className="flex flex-col gap-0.5">
          <span className="font-medium">{standardLabel[c.standard]}</span>
          <span className="font-mono text-sm text-text-muted">{c.certificateNumber}</span>
        </div>
      </td>
      <td className="px-4 py-3 align-top text-text-2">{c.issuer}</td>
      <td className="px-4 py-3 align-top whitespace-nowrap text-text-2">
        {c.materials.map(materialLabel).join(", ")}
      </td>
      <td className="px-4 py-3 align-top whitespace-nowrap text-text-2">
        {formatDate(c.validFrom)} to {formatDate(c.validTo)}
      </td>
      <td className="px-4 py-3 align-top">
        <StatusBadge status={c.status} />
        {c.status === "REJECTED" && c.rejectionReason && (
          <p className="mt-1 max-w-[340px] text-sm text-text-muted">{c.rejectionReason}</p>
        )}
      </td>
      {canReview && (
        <td className="px-4 py-3 align-top">
          {reviewable && (
            <div className="flex justify-end gap-2">
              <button
                type="button"
                className={button.small}
                disabled={busy}
                onClick={props.onVerify}
              >
                Verify
              </button>
              <button
                type="button"
                className={button.smallDanger}
                disabled={busy}
                onClick={props.onReject}
              >
                Reject
              </button>
            </div>
          )}
        </td>
      )}
    </tr>
  );
}
