import type { components } from "@/api/supplier";

export type SupplierResponse = components["schemas"]["SupplierResponse"];
export type SupplierSummary = components["schemas"]["SupplierSummary"];
export type CertificateResponse = components["schemas"]["CertificateResponse"];

export const summary = (over: Partial<SupplierSummary> = {}): SupplierSummary => ({
  id: "SUP-003",
  name: "Coastal Weavers",
  country: "IN",
  status: "APPROVED",
  trustScore: 72,
  ...over,
});

export const supplier = (over: Partial<SupplierResponse> = {}): SupplierResponse => ({
  id: "SUP-003",
  name: "Coastal Weavers",
  country: "IN",
  contactEmail: "looms@coastal.example",
  status: "APPROVED",
  trustScore: 72,
  version: 1,
  bannedReason: null,
  sites: [
    {
      id: "5b1e0a9c-0000-4000-8000-000000000001",
      name: "Coastal Weaving Mill",
      kind: "MILL",
      latitude: 13.0827,
      longitude: 80.2707,
    },
  ],
  ...over,
});

export const certificate = (over: Partial<CertificateResponse> = {}): CertificateResponse => ({
  id: "c0000000-0000-4000-8000-000000000001",
  supplierId: "SUP-003",
  standard: "GOTS",
  certificateNumber: "GOTS-DEMO-0003",
  issuer: "Control Union",
  materials: ["YARN", "FABRIC"],
  validFrom: "2026-12-09",
  validTo: "2027-12-09",
  status: "VERIFIED",
  submittedBy: "u-1",
  createdAt: "2026-12-09T08:00:00Z",
  rejectionReason: null,
  verifiedBy: null,
  ...over,
});

export const problem = (status: number, title: string, detail: string) =>
  new Response(JSON.stringify({ type: "about:blank", title, status, detail }), {
    status,
    headers: { "content-type": "application/problem+json" },
  });
