import { createFileRoute, Outlet } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";

export const Route = createFileRoute("/_app/suppliers")({
  staticData: { crumb: "Suppliers" },
  beforeLoad: requireRole("officer", "auditor"),
  component: Outlet,
});
