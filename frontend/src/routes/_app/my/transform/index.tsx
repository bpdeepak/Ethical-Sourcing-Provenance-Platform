import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { RecordTransformPage } from "@/features/record/RecordTransformPage";

export const Route = createFileRoute("/_app/my/transform/")({
  staticData: { crumb: "Record transformation" },
  beforeLoad: requireRole("supplier"),
  component: RecordTransformPage,
});
