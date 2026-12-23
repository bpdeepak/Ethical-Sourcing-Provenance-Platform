import { createFileRoute, Outlet } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";

export const Route = createFileRoute("/_app/alerts")({
  staticData: { crumb: "Alerts" },
  beforeLoad: requireRole("officer"),
  component: Outlet,
});
