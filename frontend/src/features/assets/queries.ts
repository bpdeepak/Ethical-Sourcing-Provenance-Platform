import { useQuery } from "@tanstack/react-query";
import { provenanceApi } from "@/api/client";

export const ASSET_PAGE_SIZE = 20;

export type AssetFilters = {
  status?: string;
  material?: string;
  holder?: string;
  page: number;
  size?: number;
};

export function useAssets(filters: AssetFilters) {
  return useQuery({
    queryKey: ["assets", filters],
    placeholderData: (previous) => previous,
    queryFn: async () => {
      const { status, material, holder, page, size = ASSET_PAGE_SIZE } = filters;
      const { data } = await provenanceApi.GET("/api/provenance/assets", {
        params: {
          query: {
            status: status || undefined,
            material: material || undefined,
            holder: holder || undefined,
            page,
            size,
          },
        },
      });
      if (!data) throw new Error("Empty asset list");
      return data;
    },
  });
}

export function useAsset(id: string) {
  return useQuery({
    queryKey: ["asset", id],
    queryFn: async () => {
      const { data } = await provenanceApi.GET("/api/provenance/assets/{id}", {
        params: { path: { id } },
      });
      if (!data) throw new Error("Empty asset response");
      return { ...data, events: oldestFirst(data.events) };
    },
  });
}

type Timed = { occurredAt: string };

/** The API lists events newest first; every consumer numbers them from the oldest. */
export function oldestFirst<T extends Timed>(events: T[]): T[] {
  return events
    .map((e, i) => ({ e, i }))
    .sort((a, b) => a.e.occurredAt.localeCompare(b.e.occurredAt) || b.i - a.i)
    .map(({ e }) => e);
}

export function useTrace(id: string, direction: "back" | "forward", enabled = true) {
  return useQuery({
    queryKey: ["trace", id, direction],
    enabled,
    queryFn: async () => {
      const { data } = await provenanceApi.GET("/api/provenance/assets/{id}/trace", {
        params: { path: { id }, query: { direction } },
      });
      if (!data) throw new Error("Empty trace response");
      return data;
    },
  });
}
