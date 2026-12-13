import { useQuery } from "@tanstack/react-query";
import { useMemo } from "react";
import { supplierApi } from "@/api/client";
import type { components } from "@/api/supplier";

export type DirectoryEntry = components["schemas"]["DirectoryEntry"];

const FIVE_MINUTES = 5 * 60_000;
const none: DirectoryEntry[] = [];

/** Names for supplier and site ids; unresolved ids return null so callers decide the fallback. */
export function useDirectory(ids?: string[]) {
  const key = ids ? [...new Set(ids)].sort() : undefined;
  const { data, isError } = useQuery({
    queryKey: ["directory", key ?? "all"],
    enabled: key === undefined || key.length > 0,
    staleTime: FIVE_MINUTES,
    queryFn: async () => {
      const { data } = await supplierApi.GET("/api/suppliers/directory", {
        params: { query: key ? { ids: key } : {} },
      });
      return data ?? none;
    },
  });
  const entries = data ?? none;

  return useMemo(() => {
    const suppliers = new Map(entries.map((e) => [e.id, e.name]));
    const sites = new Map(entries.flatMap((e) => e.sites.map((s) => [s.id, s.name] as const)));
    return {
      entries,
      failed: isError,
      supplierName: (id: string) => suppliers.get(id) ?? null,
      siteName: (id: string) => sites.get(id) ?? null,
    };
  }, [entries, isError]);
}
