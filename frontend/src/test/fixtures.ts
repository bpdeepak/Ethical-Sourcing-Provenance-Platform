import type { components } from "@/api/provenance";

export type Node = components["schemas"]["Node"];
export type Edge = components["schemas"]["Edge"];
export type LineageGraph = components["schemas"]["LineageGraph"];

export const uuid = (n: number) => `${n.toString(16).padStart(8, "0")}-0000-4000-8000-000000000000`;

export function node(n: number, over: Partial<Node> = {}): Node {
  return {
    id: uuid(n),
    material: "COTTON",
    quantity: 500,
    unit: "kg",
    holderSupplierId: null,
    status: "CONSUMED",
    depth: 0,
    originType: "CREATE",
    originSiteId: uuid(900),
    originAt: "2026-12-08T08:14:00Z",
    originActorSupplierId: "SUP-1",
    ...over,
  };
}

export function edge(
  parent: number,
  child: number,
  eventId: number,
  over: Partial<Edge> = {},
): Edge {
  return {
    parent: uuid(parent),
    child: uuid(child),
    eventId: uuid(eventId),
    siteId: uuid(900),
    recordedAt: "2026-12-09T14:05:00Z",
    ...over,
  };
}

export type AssetSummary = components["schemas"]["AssetSummary"];
export type LedgerWriteResult = components["schemas"]["LedgerWriteResult"];

export const asset = (n: number, over: Partial<AssetSummary> = {}): AssetSummary => ({
  id: uuid(n),
  material: "COTTON",
  quantity: 500,
  unit: "kg",
  status: "ACTIVE",
  holderSupplierId: "SUP-002",
  consignedTo: null,
  siteId: uuid(901),
  headHash: "h",
  createdAt: "2026-12-09T08:00:00Z",
  ...over,
});

export const assetPage = (
  content: AssetSummary[],
  page = 0,
  size = 20,
  total = content.length,
) => ({
  content,
  page,
  size,
  total,
});

export const writeResult = (over: Partial<LedgerWriteResult> = {}): LedgerWriteResult => ({
  type: "TRANSFORM",
  eventId: uuid(700),
  hash: "hash",
  replayed: false,
  assets: [],
  ...over,
});
