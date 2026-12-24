import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { RulesPage } from "@/features/rules/RulesPage";

export const Route = createFileRoute("/_app/rules/")({
  staticData: { crumb: "Rules" },
  beforeLoad: requireRole("officer"),
  component: RulesPage,
});
