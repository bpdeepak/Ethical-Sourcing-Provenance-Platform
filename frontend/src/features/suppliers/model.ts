import type { components } from "@/api/supplier";

export type CertificateResponse = components["schemas"]["CertificateResponse"];
export type SupplierResponse = components["schemas"]["SupplierResponse"];
export type SupplierStatus = components["schemas"]["SupplierSummary"]["status"];
export type Transition = "approve" | "reject" | "ban" | "reinstate";
export type CertificateStandard = components["schemas"]["CertificateResponse"]["standard"];
export type TrustCause = components["schemas"]["TrustChangeResponse"]["cause"];
export type SiteKind = components["schemas"]["SiteRequest"]["kind"];

// Mirrors Supplier.requireStatus: one legal source state per target.
const TRANSITIONS: Record<SupplierStatus, Transition[]> = {
  PENDING: ["approve", "reject"],
  APPROVED: ["ban"],
  BANNED: ["reinstate"],
  REJECTED: [],
};

export const allowedTransitions = (status: SupplierStatus): Transition[] => TRANSITIONS[status];

export const STATUS_FILTERS: SupplierStatus[] = ["PENDING", "APPROVED", "REJECTED", "BANNED"];

export const standardLabel: Record<CertificateStandard, string> = {
  FAIR_TRADE: "Fair Trade",
  GOTS: "GOTS",
  OEKO_TEX: "OEKO-TEX",
  SA8000: "SA8000",
  BCI: "BCI",
  RCS: "RCS",
};

export const causeLabel: Record<TrustCause, string> = {
  CERTIFICATE_EXPIRED: "Certificate expired",
  AUDIT_CLOSED: "Audit closed",
  RULE_VIOLATED: "Rule violated",
};

export const siteKindLabel: Record<SiteKind, string> = {
  FARM: "Farm",
  MILL: "Mill",
  FACTORY: "Factory",
  WAREHOUSE: "Warehouse",
  OTHER: "Other",
};

export const REASON_MAX = 500;

/** Reject, ban and reinstate carry a reason; approve does not. */
export const needsReason = (t: Transition) => t !== "approve";

export const reasonError = (reason: string) =>
  reason.trim().length >= 1 && reason.length <= REASON_MAX
    ? undefined
    : `Give a reason of 1 to ${REASON_MAX} characters`;
