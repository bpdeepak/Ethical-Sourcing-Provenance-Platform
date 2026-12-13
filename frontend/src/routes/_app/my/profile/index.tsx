import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { MyProfilePage } from "@/features/me/MyProfilePage";

export const Route = createFileRoute("/_app/my/profile/")({
  staticData: { crumb: "My profile" },
  beforeLoad: requireRole("supplier"),
  component: MyProfilePage,
});
