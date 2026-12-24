import { useQueryClient, type QueryKey } from "@tanstack/react-query";
import { useEffect } from "react";
import { currentAccessToken } from "@/api/client";
import { useSession } from "@/auth/useSession";
import { startLiveStream } from "./liveStream";
import type { LiveEvent, NotificationResponse } from "./readStream";
import { emitLiveEvent } from "./useLiveEvent";

function touchedBy({ kind, subjectId }: NotificationResponse): QueryKey[] {
  switch (kind) {
    case "ALERT_RAISED":
      // An alert usually follows a trust or ban change.
      return [["alerts"], ["supplier"], ["suppliers"]];
    case "AUDIT_ASSIGNED":
    case "AUDIT_SCHEDULED":
    case "AUDIT_CLOSED":
      return [["audits"], ["audit", subjectId]];
    case "SUPPLIER_BANNED":
      return [["supplier"]];
    default:
      return [];
  }
}

// A sync follows a reconnect, so events for any of these may have been missed.
const MISSABLE: QueryKey[] = [
  ["alerts"],
  ["alert"],
  ["audits"],
  ["audit"],
  ["me"],
  ["supplier"],
  ["suppliers"],
];

/** Marks cached queries as stale when something happens; it never writes event data to them. */
export function LiveUpdates() {
  const userId = useSession().user.id;
  const queryClient = useQueryClient();

  useEffect(
    () =>
      startLiveStream({
        userId,
        token: currentAccessToken,
        onEvent(event: LiveEvent) {
          const extra =
            event.type === "notification"
              ? touchedBy(event.notification)
              : event.type === "sync"
                ? MISSABLE
                : [];
          for (const queryKey of [["notifications"], ["unread"], ...extra]) {
            void queryClient.invalidateQueries({ queryKey });
          }
          emitLiveEvent(event);
        },
      }),
    [userId, queryClient],
  );

  return null;
}
