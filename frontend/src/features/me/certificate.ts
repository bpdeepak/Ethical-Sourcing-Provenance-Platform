import type { CertificateStandard } from "@/features/suppliers/model";

export type CertificateDraft = {
  standard: CertificateStandard;
  certificateNumber: string;
  issuer: string;
  materials: string;
  validFrom: string;
  validTo: string;
};
export type CertificateErrors = Partial<Record<keyof CertificateDraft, string>>;

// Mirrors SubmitCertificateRequest; materials are typed as a comma separated list.
export const parseMaterials = (text: string) =>
  text
    .split(",")
    .map((m) => m.trim().replace(/\s+/g, "_").toUpperCase())
    .filter(Boolean);

export function validateCertificate(d: CertificateDraft): CertificateErrors {
  const e: CertificateErrors = {};
  const materials = parseMaterials(d.materials);
  if (!d.certificateNumber.trim() || d.certificateNumber.length > 64)
    e.certificateNumber = "Give a number of 1 to 64 characters";
  if (!d.issuer.trim() || d.issuer.length > 200) e.issuer = "Give an issuer of 1 to 200 characters";
  if (
    materials.length === 0 ||
    materials.length > 20 ||
    !materials.every((m) => /^[A-Z][A-Z_]{1,31}$/.test(m))
  ) {
    e.materials = "List 1 to 20 materials using letters only, separated by commas";
  }
  if (!d.validFrom) e.validFrom = "Choose a start date";
  if (!d.validTo) e.validTo = "Choose an end date";
  else if (d.validFrom && d.validTo <= d.validFrom)
    e.validTo = "End date must be after the start date";
  return e;
}
