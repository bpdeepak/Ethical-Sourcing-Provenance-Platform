import { createFileRoute } from "@tanstack/react-router";
import { AlertDetailPage } from "@/features/alerts/AlertDetailPage";

export const Route = createFileRoute("/_app/alerts/$alertId")({
  staticData: { crumb: "Alert" },
  component: function AlertRoute() {
    const { alertId } = Route.useParams();
    // Keyed so a note typed for one alert never carries over to another.
    return <AlertDetailPage key={alertId} alertId={alertId} />;
  },
});
