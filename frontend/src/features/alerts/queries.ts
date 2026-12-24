import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { complianceApi } from "@/api/client";
import type { components } from "@/api/compliance";

export type Alert = components["schemas"]["AlertResponse"];

export const ALERT_PAGE_SIZE = 20;
export const STATUSES = ["OPEN", "ACKNOWLEDGED", "RESOLVED", "DISMISSED"] as const;
export const SEVERITIES = ["LOW", "MEDIUM", "HIGH", "CRITICAL"] as const;

/** No status means open alerts, so "ALL" has to be said. */
export type AlertFilters = {
  status?: Alert["status"] | "ALL";
  severity?: Alert["severity"];
  supplierId?: string;
  page: number;
};

export function useAlerts({ status = "OPEN", severity, supplierId, page }: AlertFilters) {
  return useQuery({
    queryKey: ["alerts", { status, severity, supplierId, page }],
    placeholderData: (previous) => previous,
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/alerts", {
        params: {
          query: {
            status: status === "ALL" ? undefined : status,
            severity,
            supplierId,
            page,
            size: ALERT_PAGE_SIZE,
          },
        },
      });
      if (!data) throw new Error("Empty alert list");
      return data;
    },
  });
}

export function useAlert(id: string) {
  return useQuery({
    queryKey: ["alert", id],
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/alerts/{id}", {
        params: { path: { id } },
      });
      if (!data) throw new Error("Empty alert response");
      return data;
    },
  });
}

export type AlertWrite =
  | { kind: "acknowledge"; version: number }
  | { kind: "resolve" | "dismiss"; version: number; note: string };

export function useAlertWrite(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (write: AlertWrite) => {
      const params = { path: { id } };
      if (write.kind === "acknowledge") {
        await complianceApi.POST("/api/compliance/alerts/{id}/acknowledge", {
          params,
          body: { version: write.version },
        });
      } else {
        await complianceApi.POST(`/api/compliance/alerts/{id}/${write.kind}`, {
          params,
          body: { version: write.version, note: write.note },
        });
      }
    },
    // Returned, so the buttons stay disabled until the new version is loaded.
    onSuccess: () =>
      Promise.all(
        [["alert", id], ["alerts"], ["actions"]].map((queryKey) =>
          queryClient.invalidateQueries({ queryKey }),
        ),
      ),
  });
}
