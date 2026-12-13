import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";

// Placeholder until the screen lands (tasks 11-12).
export const Route = createFileRoute("/_app/assets/")({
  staticData: { crumb: "Assets" },
  beforeLoad: requireRole("officer"),
  component: () => <h1 className="text-xl font-medium">Assets</h1>,
});
