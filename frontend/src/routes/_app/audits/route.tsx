import { createFileRoute, Outlet } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";

export const Route = createFileRoute("/_app/audits")({
  staticData: { crumb: "Audits" },
  beforeLoad: requireRole("officer", "auditor", "supplier"),
  component: Outlet,
});
