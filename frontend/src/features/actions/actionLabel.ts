import { shortId } from "@/ui/format";

const labels: Record<string, string> = {
  "supplier.register": "Supplier registered",
  "supplier.approve": "Supplier approved",
  "supplier.reject": "Supplier rejected",
  "supplier.ban": "Supplier banned",
  "supplier.reinstate": "Supplier reinstated",
  "supplier.update-profile": "Profile updated",
  "supplier.add-site": "Site added",
  "supplier.update-site": "Site updated",
  "supplier.remove-site": "Site removed",
  "certificate.submit": "Certificate submitted",
  "certificate.verify": "Certificate verified",
  "certificate.reject": "Certificate rejected",
  "rule.create": "Rule created",
  "rule.update": "Rule updated",
  "alert.acknowledge": "Acknowledged",
  "alert.resolve": "Resolved",
  "alert.dismiss": "Dismissed",
  "audit.schedule": "Audit scheduled",
  "audit.start": "Audit started",
  "audit.add-finding": "Finding added",
  "audit.remove-finding": "Finding removed",
  "audit.close": "Audit closed",
  "audit.cancel": "Audit cancelled",
};

export const ACTIONS = Object.keys(labels);

/** A code this build does not know is shown as it is. */
export const actionLabel = (action: string) => labels[action] ?? action;

export const actorLabel = (actorId: string, actorName?: string | null) =>
  actorId === "system" ? "System" : (actorName ?? shortId(actorId));
