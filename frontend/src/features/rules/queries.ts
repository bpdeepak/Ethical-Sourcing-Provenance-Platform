import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { complianceApi } from "@/api/client";
import type { components } from "@/api/compliance";

export type Rule = components["schemas"]["RuleResponse"];
export type RuleType = components["schemas"]["RuleTypeResponse"];

export const TYPE_NAMES: Record<Rule["type"], string> = {
  YIELD_EXCEEDED: "Yield exceeded",
  TRUST_SCORE_BELOW: "Trust score below",
  SUPPLIER_BANNED: "Supplier banned",
  CERTIFICATE_EXPIRING: "Certificate expiring",
};

export type Param = {
  key: string;
  label: string;
  unit?: string;
  type?: unknown;
  minimum?: number;
  maximum?: number;
  default?: number;
  required: boolean;
};

const KNOWN: Record<string, { label: string; unit?: string }> = {
  tolerancePercent: { label: "Tolerance", unit: "%" },
  threshold: { label: "Threshold" },
  withinDays: { label: "Within", unit: "days" },
};

function fromName(key: string) {
  const words = key.replace(/([a-z0-9])([A-Z])/g, "$1 $2").replace(/_/g, " ");
  return words.charAt(0).toUpperCase() + words.slice(1).toLowerCase();
}

export function paramsOf(type: RuleType | undefined): Param[] {
  const schema = (type?.paramsSchema ?? {}) as {
    required?: string[];
    properties?: Record<string, Pick<Param, "type" | "minimum" | "maximum" | "default">>;
  };
  return Object.entries(schema.properties ?? {}).map(([key, property]) => ({
    ...property,
    ...(KNOWN[key] ?? { label: fromName(key) }),
    key,
    required: schema.required?.includes(key) ?? false,
  }));
}

export const editable = (p: Param) => p.type === "number" || p.type === "integer";

export function useRules() {
  return useQuery({
    queryKey: ["rules"],
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/rules");
      if (!data) throw new Error("Empty rule list");
      return data;
    },
  });
}

export function useRuleTypes() {
  return useQuery({
    queryKey: ["rule-types"],
    queryFn: async () => {
      const { data } = await complianceApi.GET("/api/compliance/rule-types");
      if (!data) throw new Error("Empty rule type list");
      return data;
    },
  });
}

export type RuleWrite =
  | { body: components["schemas"]["CreateRuleRequest"] }
  | { id: string; body: components["schemas"]["UpdateRuleRequest"] };

export function useRuleWrite() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (write: RuleWrite) => {
      if ("id" in write) {
        await complianceApi.PUT("/api/compliance/rules/{id}", {
          params: { path: { id: write.id } },
          body: write.body,
        });
      } else {
        await complianceApi.POST("/api/compliance/rules", { body: write.body });
      }
    },
    // Returned, so the buttons stay disabled until the new version is loaded.
    onSuccess: () =>
      Promise.all(
        [["rules"], ["actions"]].map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      ),
  });
}
