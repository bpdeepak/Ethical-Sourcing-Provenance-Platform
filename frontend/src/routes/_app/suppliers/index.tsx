import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";

// Placeholder until the screen lands (tasks 11-12).
export const Route = createFileRoute("/_app/suppliers/")({
  staticData: { crumb: "Suppliers" },
  beforeLoad: requireRole("officer", "auditor"),
  component: () => <h1 className="text-xl font-medium">Suppliers</h1>,
});
