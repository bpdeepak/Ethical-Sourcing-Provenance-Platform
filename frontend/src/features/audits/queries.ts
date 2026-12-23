import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { complianceApi } from "@/api/client";
import type { components } from "@/api/compliance";
import { standardLabel } from "@/features/suppliers/model";
import { materialLabel } from "@/ui/format";

type Schemas = components["schemas"];
export type Audit = Schemas["AuditResponse"];
export type Finding = Schemas["FindingItem"];
export type Outcome = Schemas["CloseAuditRequest"]["outcome"];
export type NewFinding = Pick<Finding, "category" | "severity" | "description"> & {
  evidence?: string;
};
export type FindingDraft = Required<NewFinding>;
export const EMPTY_FINDING: FindingDraft = {
  category: "LABOUR",
  severity: "MINOR",
  description: "",
  evidence: "",
};

export const AUDIT_PAGE_SIZE = 20;
export const STATUSES = ["SCHEDULED", "IN_PROGRESS", "CLOSED", "CANCELLED"] as const;

export const standardName = (code: string) =>
  (standardLabel as Partial<Record<string, string>>)[code] ?? materialLabel(code);

export const auditTitle = (a: Audit) =>
  `${standardName(a.standard)} audit of ${a.supplierName ?? a.supplierId}`;

export type AuditFilters = { status?: Audit["status"]; supplierId?: string; page: number };

export function useAudits({ status, supplierId, page }: AuditFilters) {
  return useQuery({
    queryKey: ["audits", { status, supplierId, page }],
    placeholderData: (previous) => previous,
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/audits", {
        params: { query: { status, supplierId, page, size: AUDIT_PAGE_SIZE } },
      });
      if (!data) throw new Error("Empty audit list");
      return data;
    },
  });
}

export function useAudit(id: string) {
  return useQuery({
    queryKey: ["audit", id],
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/audits/{id}", {
        params: { path: { id } },
      });
      if (!data) throw new Error("Empty audit response");
      return data;
    },
  });
}

/** Officers only; the API refuses everyone else. */
export function useAuditors(enabled: boolean) {
  return useQuery({
    queryKey: ["auditors"],
    enabled,
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/auditors");
      if (!data) throw new Error("Empty auditor list");
      return data;
    },
  });
}

export function useScheduleAudit() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (body: Schemas["ScheduleAuditRequest"]) => {
      await complianceApi.POST("/api/compliance/audits", { body });
    },
    onSuccess: () =>
      Promise.all(
        [["audits"], ["actions"]].map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      ),
  });
}

export type AuditWrite =
  | { kind: "start" }
  | { kind: "cancel"; reason: string }
  | { kind: "add"; finding: NewFinding }
  | { kind: "remove"; findingId: string }
  | { kind: "close"; outcome: Outcome; summary: string };

export function useAuditWrite(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (write: AuditWrite) => {
      const params = { path: { id } };
      switch (write.kind) {
        case "start":
          await complianceApi.POST("/api/compliance/audits/{id}/start", { params });
          break;
        case "cancel":
          await complianceApi.POST("/api/compliance/audits/{id}/cancel", {
            params,
            body: { reason: write.reason },
          });
          break;
        case "add":
          await complianceApi.POST("/api/compliance/audits/{id}/findings", {
            params,
            body: write.finding,
          });
          break;
        case "remove":
          await complianceApi.DELETE("/api/compliance/audits/{id}/findings/{findingId}", {
            params: { path: { id, findingId: write.findingId } },
          });
          break;
        case "close":
          await complianceApi.POST("/api/compliance/audits/{id}/close", {
            params,
            body: { outcome: write.outcome, summary: write.summary },
          });
      }
    },
    // Also after a failure, so a refused write shows the audit as it is now.
    onSettled: (_data, _error, write) =>
      Promise.all(
        [
          ["audit", id],
          ["audits"],
          ["actions"],
          ...(write.kind === "close" ? [["supplier"], ["suppliers"]] : []),
        ].map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      ),
  });
}
