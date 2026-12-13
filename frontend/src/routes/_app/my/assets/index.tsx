import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";

// Placeholder until the screen lands (tasks 11-12).
export const Route = createFileRoute("/_app/my/assets/")({
  staticData: { crumb: "My assets" },
  beforeLoad: requireRole("supplier"),
  component: () => <h1 className="text-xl font-medium">My assets</h1>,
});
