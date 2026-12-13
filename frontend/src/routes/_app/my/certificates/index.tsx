import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { MyCertificatesPage } from "@/features/me/MyCertificatesPage";

export const Route = createFileRoute("/_app/my/certificates/")({
  staticData: { crumb: "My certificates" },
  beforeLoad: requireRole("supplier"),
  component: MyCertificatesPage,
});
