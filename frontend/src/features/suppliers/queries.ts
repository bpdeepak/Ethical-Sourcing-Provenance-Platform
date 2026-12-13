import { useQuery, useQueryClient } from "@tanstack/react-query";
import { supplierApi } from "@/api/client";
import type { SupplierStatus } from "./model";

export const PAGE_SIZE = 20;

type ListParams = { status?: SupplierStatus; q: string; page: number };

export function useSuppliers({ status, q, page }: ListParams) {
  return useQuery({
    queryKey: ["suppliers", { status, q, page }],
    placeholderData: (previous) => previous,
    queryFn: async () => {
      const { data } = await supplierApi.GET("/api/suppliers", {
        params: { query: { status, q: q || undefined, page, size: PAGE_SIZE } },
      });
      if (!data) throw new Error("Empty supplier list");
      return data;
    },
  });
}

export function useSupplier(id: string | undefined) {
  return useQuery({
    queryKey: ["supplier", id],
    enabled: Boolean(id),
    queryFn: async () => {
      const { data } = await supplierApi.GET("/api/suppliers/{id}", {
        params: { path: { id: id! } },
      });
      if (!data) throw new Error("Empty supplier response");
      return data;
    },
  });
}

export function useCertificates(supplierId: string) {
  return useQuery({
    queryKey: ["supplier", supplierId, "certificates"],
    queryFn: async () => {
      const { data } = await supplierApi.GET("/api/suppliers/{supplierId}/certificates", {
        params: { path: { supplierId } },
      });
      return data ?? [];
    },
  });
}

export function useTrustHistory(supplierId: string) {
  return useQuery({
    queryKey: ["supplier", supplierId, "history"],
    queryFn: async () => {
      const { data } = await supplierApi.GET("/api/suppliers/{supplierId}/trust-score/history", {
        params: { path: { supplierId } },
      });
      return data ?? [];
    },
  });
}

export function useMe() {
  return useQuery({
    queryKey: ["me"],
    staleTime: 5 * 60_000,
    queryFn: async () => {
      const { data } = await supplierApi.GET("/api/suppliers/me");
      if (!data) throw new Error("Empty me response");
      return data;
    },
  });
}

/** After any write, the list and every query of this supplier are stale. */
export function useRefreshSupplier(id: string) {
  const client = useQueryClient();
  return () =>
    Promise.all([
      client.invalidateQueries({ queryKey: ["suppliers"] }),
      client.invalidateQueries({ queryKey: ["supplier", id] }),
    ]);
}
