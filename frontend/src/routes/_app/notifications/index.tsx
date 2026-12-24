import { createFileRoute } from "@tanstack/react-router";
import { requireRole } from "@/auth/guards";
import { NotificationsPage } from "@/features/notifications/NotificationsPage";

export const Route = createFileRoute("/_app/notifications/")({
  staticData: { crumb: "Notifications" },
  beforeLoad: requireRole("officer", "auditor", "supplier"),
  validateSearch: (s: Record<string, unknown>): { unread?: boolean; page?: number } => {
    const page = Number(s.page);
    return {
      unread: s.unread === true || undefined,
      page: Number.isInteger(page) && page > 0 ? page : undefined,
    };
  },
  component: function NotificationsRoute() {
    const { unread = false, page = 0 } = Route.useSearch();
    const navigate = Route.useNavigate();
    return (
      <NotificationsPage
        unread={unread}
        page={page}
        onChange={(nextUnread, nextPage) =>
          void navigate({
            search: { unread: nextUnread || undefined, page: nextPage || undefined },
          })
        }
      />
    );
  },
});
