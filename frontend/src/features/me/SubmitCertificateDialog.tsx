import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { supplierApi } from "@/api/client";
import { standardLabel, type CertificateStandard } from "@/features/suppliers/model";
import { useRefreshSupplier } from "@/features/suppliers/queries";
import { button, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import {
  parseMaterials,
  validateCertificate,
  type CertificateDraft,
  type CertificateErrors,
} from "./certificate";

const empty: CertificateDraft = {
  standard: "GOTS",
  certificateNumber: "",
  issuer: "",
  materials: "",
  validFrom: "",
  validTo: "",
};

export function SubmitCertificateDialog({
  supplierId,
  onClose,
}: {
  supplierId: string;
  onClose: () => void;
}) {
  const refresh = useRefreshSupplier(supplierId);
  const [draft, setDraft] = useState(empty);
  const [errors, setErrors] = useState<CertificateErrors>({});

  const submitCert = useMutation({
    mutationFn: async (d: CertificateDraft) => {
      await supplierApi.POST("/api/suppliers/{supplierId}/certificates", {
        params: { path: { supplierId } },
        body: {
          standard: d.standard,
          certificateNumber: d.certificateNumber.trim(),
          issuer: d.issuer.trim(),
          materials: parseMaterials(d.materials),
          validFrom: d.validFrom,
          validTo: d.validTo,
        },
      });
    },
    onSuccess: async () => {
      await refresh();
      onClose();
    },
  });

  const set = (key: keyof CertificateDraft) => (e: { target: { value: string } }) =>
    setDraft((d) => ({ ...d, [key]: e.target.value }));

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const found = validateCertificate(draft);
    setErrors(found);
    if (Object.keys(found).length === 0) submitCert.mutate(draft);
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title="Submit certificate"
      description="Enter the certificate details. An officer checks them against the issuer."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <Field label="Standard">
          {(p) => (
            <select {...p} className={inputClass} value={draft.standard} onChange={set("standard")}>
              {(Object.keys(standardLabel) as CertificateStandard[]).map((k) => (
                <option key={k} value={k}>
                  {standardLabel[k]}
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field label="Certificate number" error={errors.certificateNumber}>
          {(p) => (
            <input
              {...p}
              className={`${inputClass} font-mono text-sm`}
              value={draft.certificateNumber}
              onChange={set("certificateNumber")}
            />
          )}
        </Field>
        <Field label="Issuer" error={errors.issuer}>
          {(p) => (
            <input {...p} className={inputClass} value={draft.issuer} onChange={set("issuer")} />
          )}
        </Field>
        <Field
          label="Materials"
          error={errors.materials}
          hint="Separated by commas, for example cotton, yarn"
        >
          {(p) => (
            <input
              {...p}
              className={inputClass}
              value={draft.materials}
              onChange={set("materials")}
            />
          )}
        </Field>
        <div className="grid grid-cols-2 gap-4">
          <Field label="Valid from" error={errors.validFrom}>
            {(p) => (
              <input
                {...p}
                type="date"
                className={inputClass}
                value={draft.validFrom}
                onChange={set("validFrom")}
              />
            )}
          </Field>
          <Field label="Valid to" error={errors.validTo}>
            {(p) => (
              <input
                {...p}
                type="date"
                className={inputClass}
                value={draft.validTo}
                onChange={set("validTo")}
              />
            )}
          </Field>
        </div>
        {submitCert.error && <ProblemNotice problem={submitCert.error} />}
        <div className="flex justify-end gap-2">
          <button type="button" className={button.secondary} onClick={onClose}>
            Cancel
          </button>
          <button type="submit" className={button.primary} disabled={submitCert.isPending}>
            Submit
          </button>
        </div>
      </form>
    </Dialog>
  );
}
