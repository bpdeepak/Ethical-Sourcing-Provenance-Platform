import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { MyAssetsPage } from "@/features/assets/MyAssetsPage";

export const Route = createFileRoute("/_app/my/assets/")({
  staticData: { crumb: "My assets" },
  beforeLoad: requireRole("supplier"),
  component: MyAssetsPage,
});
