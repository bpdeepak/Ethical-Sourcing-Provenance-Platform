import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { RecordHarvestPage } from "@/features/record/RecordHarvestPage";

export const Route = createFileRoute("/_app/my/harvest/")({
  staticData: { crumb: "Record harvest" },
  beforeLoad: requireRole("supplier"),
  component: RecordHarvestPage,
});
