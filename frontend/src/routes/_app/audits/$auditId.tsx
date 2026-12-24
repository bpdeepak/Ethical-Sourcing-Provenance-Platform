import { createFileRoute } from "@tanstack/react-router";
import { AuditDetailPage } from "@/features/audits/AuditDetailPage";

export const Route = createFileRoute("/_app/audits/$auditId")({
  staticData: { crumb: "Audit" },
  component: function AuditRoute() {
    const { auditId } = Route.useParams();
    // Keyed so a finding typed for one audit never carries over to another.
    return <AuditDetailPage key={auditId} auditId={auditId} />;
  },
});
