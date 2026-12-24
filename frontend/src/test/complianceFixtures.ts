import type { components } from "@/api/compliance";
import type { components as notificationComponents } from "@/api/notification";
import { uuid } from "./fixtures";

type Schemas = components["schemas"];
type NotificationSchemas = notificationComponents["schemas"];

export const alert = (over: Partial<Schemas["AlertResponse"]> = {}): Schemas["AlertResponse"] => ({
  id: uuid(1),
  ruleId: uuid(2),
  ruleType: "YIELD_EXCEEDED",
  severity: "HIGH",
  status: "OPEN",
  supplierId: "SUP-002",
  supplierName: "Kaveri Mills",
  title: "Yield exceeded at SUP-002",
  raisedAt: "2026-12-21T09:30:00Z",
  updatedAt: "2026-12-21T09:30:00Z",
  version: 0,
  violations: [],
  ...over,
});

export const rule = (over: Partial<Schemas["RuleResponse"]> = {}): Schemas["RuleResponse"] => ({
  id: uuid(2),
  name: "Yield tolerance",
  type: "YIELD_EXCEEDED",
  severity: "HIGH",
  params: { tolerancePercent: 5 },
  enabled: true,
  createdAt: "2026-12-14T08:00:00Z",
  updatedAt: "2026-12-14T08:00:00Z",
  version: 0,
  ...over,
});

export const ruleTypes: Schemas["RuleTypeResponse"][] = [
  {
    code: "YIELD_EXCEEDED",
    description: "A transformation outputs more than its inputs can yield, beyond the tolerance",
    trigger: "LedgerTransform",
    affectsTrust: true,
    paramsSchema: {
      type: "object",
      additionalProperties: false,
      properties: { tolerancePercent: { type: "number", minimum: 0, maximum: 100, default: 5 } },
    },
  },
  {
    code: "TRUST_SCORE_BELOW",
    description: "A supplier's trust score drops below the threshold",
    trigger: "TrustChanged",
    affectsTrust: false,
    paramsSchema: {
      type: "object",
      required: ["threshold"],
      additionalProperties: false,
      properties: { threshold: { type: "integer", minimum: 0, maximum: 100 } },
    },
  },
];

export const audit = (over: Partial<Schemas["AuditResponse"]> = {}): Schemas["AuditResponse"] => ({
  id: uuid(3),
  supplierId: "SUP-002",
  supplierName: "Kaveri Mills",
  auditorId: "u-1",
  standard: "SA8000",
  scope: "Spinning floor",
  dueDate: "2027-01-15",
  status: "SCHEDULED",
  findings: [],
  version: 0,
  ...over,
});

export const notification = (
  over: Partial<NotificationSchemas["NotificationResponse"]> = {},
): NotificationSchemas["NotificationResponse"] => ({
  id: uuid(4),
  kind: "ALERT_RAISED",
  severity: "HIGH",
  title: "Yield exceeded at SUP-002",
  body: "A new alert needs attention.",
  subjectType: "ALERT",
  subjectId: uuid(1),
  supplierId: "SUP-002",
  read: false,
  occurredAt: "2026-12-21T09:30:00Z",
  createdAt: "2026-12-21T09:30:01Z",
  ...over,
});

export const action = (
  over: Partial<NotificationSchemas["ActionResponse"]> = {},
): NotificationSchemas["ActionResponse"] => ({
  eventId: uuid(5),
  action: "ALERT_ACKNOWLEDGED",
  actorId: "u-1",
  actorName: "Asha Rao",
  actorRoles: ["officer"],
  subjectType: "ALERT",
  subjectId: uuid(1),
  occurredAt: "2026-12-21T10:00:00Z",
  recordedAt: "2026-12-21T10:00:01Z",
  ...over,
});

/** One page of a Spring `PagedModel`. */
export const paged = <T>(content: T[], total = content.length) => ({
  content,
  page: { number: 0, size: 20, totalElements: total, totalPages: Math.ceil(total / 20) },
});
